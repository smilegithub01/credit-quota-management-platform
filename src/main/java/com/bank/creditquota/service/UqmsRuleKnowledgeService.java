package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.ControlRulePolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * UQMS 权威业务规则知识库与确定性检索服务（严格 sideEffect=false，零向量库、零 tool calling）。
 * <p>
 * 设计原则：
 * 1. 所有静态基线规则与错误码均对照仓库真实代码与枚举（UqmsErrorCode / GroupSharedLimitService /
 *    LockBucketService / FxRevalService / CpGateService），禁止编造。
 * 2. 查询时动态叠加 t_control_rule_policy 实时策略（HARD_BLOCK/SOFT_WARN/WHITELIST、阈值、share_mode）；
 *    表未建或查询异常时平滑回退内置静态基线并显式标注 source。
 * 3. 输出受字符上限控制（MAX_RULE_CONTEXT_CHARS），避免挤压 LLM 回复 token。
 */
@Service
public class UqmsRuleKnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(UqmsRuleKnowledgeService.class);

    public static final String SOURCE_LIVE_POLICY = "LIVE_POLICY";
    public static final String SOURCE_STATIC_BASELINE = "STATIC_BASELINE";
    public static final int MAX_RULE_CONTEXT_CHARS = 1800;
    public static final int MAX_MATCHED_RULES = 6;
    public static final int MIN_TOP_RULES = 3;

    private static final Pattern ERROR_CODE_PATTERN = Pattern.compile("(?i)(?:UQMS-)?([BS]0\\d{2})");

    private static final List<String> CORE_INVARIANTS = List.of(
            "敞口口径：敞口 = 名义金额 - 低风险缓释（一般押品仅作备注，不抵扣敞口）。",
            "循环规则：NON_REVOLVING 下 REPAY 不恢复可用额，仅 RELEASE / EXPIRE_RELEASE 恢复。",
            "数据域隔离：STORY 为主账本，SIM / DEMO_ 为演练数据；融合中心只做批复承接与占用管控（不产生授信、不管押品、只做额度预警）。",
            "复核原则：涉及调剂、解冻、差错调账、白名单、补录强制 Maker ≠ Checker；所有 AI 接口严格 sideEffect=false。"
    );

    private final ControlRulePolicyService policyService;
    private final List<RuleEntry> baselineRules;

    @Autowired
    public UqmsRuleKnowledgeService(@Autowired(required = false) ControlRulePolicyService policyService) {
        this.policyService = policyService;
        this.baselineRules = buildBaselineRules();
    }

    /**
     * 只读规则检索（供 GET /api/v1/ai/rules/knowledge 与前端规则速查引用）。
     */
    public Map<String, Object> searchRules(String question, String routePath) {
        LivePolicySnapshot snapshot = loadLivePolicies();
        List<ScoredRule> scored = rankRules(question, routePath, snapshot.byCode);

        List<Map<String, Object>> items = new ArrayList<>();
        for (ScoredRule sr : scored) {
            items.add(sr.toViewMap(snapshot.source));
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sideEffect", false);
        res.put("policySource", snapshot.source);
        res.put("livePolicyCount", snapshot.byCode.size());
        res.put("query", question != null ? question.trim() : "");
        res.put("route", routePath != null ? routePath.trim() : "");
        res.put("coreInvariants", CORE_INVARIANTS);
        res.put("matchedCount", items.size());
        res.put("matchedRules", items);
        return res;
    }

    /**
     * 构建注入 LLM Prompt 的紧凑权威规则上下文（长度严格不超过 MAX_RULE_CONTEXT_CHARS）。
     */
    public String buildRuleContext(String question, String routePath) {
        LivePolicySnapshot snapshot = loadLivePolicies();
        List<ScoredRule> scored = rankRules(question, routePath, snapshot.byCode);

        StringBuilder sb = new StringBuilder();
        sb.append("【UQMS 核心不变量（权威基线，不得违背）】\n");
        for (String inv : CORE_INVARIANTS) {
            sb.append("- ").append(inv).append("\n");
        }
        sb.append("【匹配业务规则（来源：")
                .append(SOURCE_LIVE_POLICY.equals(snapshot.source) ? "实时策略库+内置基线" : "内置静态基线")
                .append("）】\n");

        for (ScoredRule sr : scored) {
            String line = formatRuleLine(sr);
            if (sb.length() + line.length() > MAX_RULE_CONTEXT_CHARS) {
                break;
            }
            sb.append(line);
        }

        if (sb.length() > MAX_RULE_CONTEXT_CHARS) {
            return sb.substring(0, MAX_RULE_CONTEXT_CHARS);
        }
        return sb.toString().trim();
    }

    /**
     * 离线模板兜底模式：当用户提问命中特定业务规则时，直接返回权威规则条目摘要。
     */
    public String buildRuleFallbackAnswer(String question, String routePath) {
        LivePolicySnapshot snapshot = loadLivePolicies();
        List<ScoredRule> scored = rankRules(question, routePath, snapshot.byCode);
        if (scored.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("已按 UQMS 权威规则库返回相关规则说明（sideEffect=false，来源：");
        sb.append(SOURCE_LIVE_POLICY.equals(snapshot.source) ? "实时策略库+内置基线" : "内置静态基线");
        sb.append("）：\n");
        int limit = Math.min(4, scored.size());
        for (int i = 0; i < limit; i++) {
            ScoredRule sr = scored.get(i);
            sb.append(i + 1).append(". 【").append(sr.entry.code).append("】")
                    .append(sr.entry.title).append("：").append(sr.entry.summary);
            if (sr.livePolicyNote != null && !sr.livePolicyNote.isBlank()) {
                sb.append("（").append(sr.livePolicyNote).append("）");
            }
            sb.append("\n");
        }
        return sb.toString().trim();
    }

    /**
     * 判断问题是否明显命中业务规则关键词或错误码（用于离线兜底优先级决策）。
     */
    public boolean isRuleQuestion(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.toLowerCase(Locale.ROOT);
        if (ERROR_CODE_PATTERN.matcher(q).find()) {
            return true;
        }
        for (RuleEntry r : baselineRules) {
            for (String kw : r.keywords) {
                if (q.contains(kw.toLowerCase(Locale.ROOT))) {
                    return true;
                }
            }
        }
        return false;
    }

    private LivePolicySnapshot loadLivePolicies() {
        if (policyService == null) {
            return new LivePolicySnapshot(SOURCE_STATIC_BASELINE, Collections.emptyMap());
        }
        try {
            List<ControlRulePolicy> policies = policyService.listPolicies(null, null);
            if (policies == null || policies.isEmpty()) {
                return new LivePolicySnapshot(SOURCE_STATIC_BASELINE, Collections.emptyMap());
            }
            Map<String, ControlRulePolicy> byCode = new LinkedHashMap<>();
            for (ControlRulePolicy p : policies) {
                if (p != null && p.getRuleCode() != null && !p.getRuleCode().isBlank()) {
                    byCode.put(p.getRuleCode().trim().toUpperCase(Locale.ROOT), p);
                }
            }
            if (byCode.isEmpty()) {
                return new LivePolicySnapshot(SOURCE_STATIC_BASELINE, Collections.emptyMap());
            }
            return new LivePolicySnapshot(SOURCE_LIVE_POLICY, byCode);
        } catch (Exception e) {
            log.debug("uqms_rule_knowledge live_policy_fallback type={}", e.getClass().getSimpleName());
            return new LivePolicySnapshot(SOURCE_STATIC_BASELINE, Collections.emptyMap());
        }
    }

    private List<ScoredRule> rankRules(String question, String routePath, Map<String, ControlRulePolicy> liveByCode) {
        String q = question != null ? question.trim().toLowerCase(Locale.ROOT) : "";
        String route = routePath != null ? routePath.trim().toLowerCase(Locale.ROOT) : "";

        String matchedErrCode = null;
        Matcher m = ERROR_CODE_PATTERN.matcher(q);
        if (m.find()) {
            matchedErrCode = "UQMS-" + m.group(1).toUpperCase(Locale.ROOT);
        }

        List<ScoredRule> list = new ArrayList<>();
        for (RuleEntry r : baselineRules) {
            int score = 0;
            if (!q.isEmpty()) {
                if (q.contains(r.code.toLowerCase(Locale.ROOT))) {
                    score += 10;
                }
                for (String kw : r.keywords) {
                    if (q.contains(kw.toLowerCase(Locale.ROOT))) {
                        score += kw.length() >= 4 ? 4 : 2;
                    }
                }
            }
            if (!route.isEmpty()) {
                for (String rt : r.routes) {
                    if (route.contains(rt)) {
                        score += 3;
                    }
                }
            }
            if (matchedErrCode != null && r.errorCodes.contains(matchedErrCode)) {
                score += 12;
            }
            String liveNote = buildLivePolicyNote(r, liveByCode);
            list.add(new ScoredRule(r, score, liveNote));
        }

        // 若提问精确命中真实 UqmsErrorCode，动态附加一条错误码速查条目
        if (matchedErrCode != null) {
            UqmsErrorCode.fromCode(matchedErrCode).ifPresent(ec -> {
                RuleEntry dynamic = new RuleEntry(
                        ec.getCode(),
                        "ERROR_CODE",
                        ec.getHttpSemantic(),
                        ec.getMessage() + "（HTTP " + ec.getHttpStatus() + "）",
                        List.of(ec.getCode()),
                        List.of(),
                        List.of(ec.getCode()),
                        List.of(),
                        "UqmsErrorCode"
                );
                list.add(new ScoredRule(dynamic, 100, null));
            });
        }

        list.sort(Comparator.comparingInt((ScoredRule sr) -> sr.score).reversed());

        List<ScoredRule> selected = new ArrayList<>();
        for (ScoredRule sr : list) {
            if (selected.size() >= MAX_MATCHED_RULES) {
                break;
            }
            if (sr.score > 0 || selected.size() < MIN_TOP_RULES) {
                selected.add(sr);
            }
        }
        return selected;
    }

    private String buildLivePolicyNote(RuleEntry entry, Map<String, ControlRulePolicy> liveByCode) {
        if (liveByCode.isEmpty() || entry.policyCodes.isEmpty()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String code : entry.policyCodes) {
            ControlRulePolicy p = liveByCode.get(code.toUpperCase(Locale.ROOT));
            if (p == null) {
                continue;
            }
            StringBuilder pb = new StringBuilder();
            pb.append(p.getRuleCode()).append("=").append(p.getControlLevel());
            if (p.getThresholdValue() != null) {
                pb.append(" 阈值:").append(p.getThresholdValue().stripTrailingZeros().toPlainString());
                if (p.getThresholdUnit() != null && !p.getThresholdUnit().isBlank()) {
                    pb.append(p.getThresholdUnit());
                }
            }
            if (p.getShareMode() != null && !p.getShareMode().isBlank()) {
                pb.append(" 模式:").append(p.getShareMode());
            }
            if (Boolean.FALSE.equals(p.getEnabled())) {
                pb.append(" [已停用]");
            }
            parts.add(pb.toString());
        }
        return parts.isEmpty() ? null : "实时策略: " + String.join("; ", parts);
    }

    private String formatRuleLine(ScoredRule sr) {
        StringBuilder sb = new StringBuilder();
        sb.append("- [").append(sr.entry.code).append("] ").append(sr.entry.title)
                .append("：").append(sr.entry.summary);
        if (sr.livePolicyNote != null && !sr.livePolicyNote.isBlank()) {
            sb.append("（").append(sr.livePolicyNote).append("）");
        }
        sb.append("\n");
        return sb.toString();
    }

    private List<RuleEntry> buildBaselineRules() {
        return List.of(
                new RuleEntry(
                        "LEDGER_EXPOSURE_FORMULA",
                        "LEDGER",
                        "敞口计算口径与一般押品边界",
                        "敞口 = 名义金额 - 低风险缓释（现金/存单/国债等）。一般押品仅作「备注，不抵扣」敞口；非低风险缓释品拒绝冲减授信敞口（UQMS-B020）。",
                        List.of("敞口", "名义", "低风险", "缓释", "一般押品", "押品", "不抵扣", "抵扣", "b020"),
                        List.of("/preflight", "/query"),
                        List.of("UQMS-B020"),
                        List.of("EXPOSURE_OVER_LIMIT"),
                        "UnifiedCreditService / UqmsErrorCode.B020"
                ),
                new RuleEntry(
                        "LEDGER_REVOLVING_MODE",
                        "LEDGER",
                        "循环 vs 非循环额度恢复规则",
                        "NON_REVOLVING（非循环）额度下 REPAY（还款）不恢复可用额，仅 RELEASE / EXPIRE_RELEASE 恢复；违规按 UQMS-B012（HTTP 422）拦截。REVOLVING（循环）额度支持还款恢复。",
                        List.of("循环", "非循环", "non_revolving", "revolving", "还款", "repay", "release", "恢复", "b012"),
                        List.of("/lifecycle", "/preflight", "/query"),
                        List.of("UQMS-B012"),
                        List.of(),
                        "UqmsErrorCode.B012 / LedgerEngine"
                ),
                new RuleEntry(
                        "MITIGANT_MODE_EXCLUSIVE",
                        "LEDGER",
                        "缓释挂载模式互斥",
                        "同一额度节点禁止混用 PER_CONTRACT（逐笔）与 POOL_NETTING（池化净额）两种缓释模式，冲突返回 UQMS-B021；分摊超净值上限返回 UQMS-B022。",
                        List.of("per_contract", "pool_netting", "逐笔", "池化", "互斥", "缓释模式", "分摊", "b021", "b022"),
                        List.of("/preflight", "/rules"),
                        List.of("UQMS-B021", "UQMS-B022"),
                        List.of(),
                        "UqmsErrorCode.B021 / B022"
                ),
                new RuleEntry(
                        "GROUP_SHARED_LIMIT",
                        "GROUP",
                        "集团父子共享上限与双层限额",
                        "客户限额与授信额度双层校验，支持独享（EXCLUSIVE）与共享（SHARED）分项调剂；GroupSharedLimitService 严禁 INDIVIDUAL 个人客户作集团母体，聚合含 RUNOFF 旧批复存量且按节点与批复去重不双算，成员占用合计不超集团限额（UQMS-B005）。",
                        List.of("集团", "共享", "独享", "shared", "exclusive", "runoff", "母体", "individual", "双算", "成员", "上级", "客户限额", "调剂", "b005"),
                        List.of("/query", "/preflight", "/rules"),
                        List.of("UQMS-B005"),
                        List.of("GROUP_SHARED_LIMIT_CAP", "CUSTOMER_LIMIT_CAP", "SHARE_MODE_ADJUST"),
                        "GroupSharedLimitService / UqmsErrorCode.B005"
                ),
                new RuleEntry(
                        "LOCK_BUCKET_DECOUPLED",
                        "LOCK",
                        "多源锁桶与 FROZEN 解耦",
                        "FROZEN 状态与 t_credit_node_lock 多源锁桶解耦，各锁源按 sourceRefNo 各解各的锁（EWS_HARD / MANUAL_RISK / COLLATERAL_BREACH / FX_REVAL_BREACH / JUDICIAL / APPROVAL_CANCEL / LIMIT_REDUCTION_LOCK）。RECON_BREAK 差异挂锁不自动调账，须人工核平并复核。到期拦截 NEW_OCCUPY（UQMS-B006）。",
                        List.of("锁桶", "冻结", "frozen", "ews_hard", "collateral_breach", "recon_break", "对账", "差异", "挂锁", "自动调账", "limit_reduction_lock", "到期", "new_occupy", "b006", "b007"),
                        List.of("/recon", "/lifecycle", "/alerts"),
                        List.of("UQMS-B006", "UQMS-B007"),
                        List.of("RECON_BREAK_LOCK", "EXPIRING_SOON_DAYS", "PRE_OCCUPY_TIMEOUT_MIN"),
                        "LockBucketService / ReconBreakService"
                ),
                new RuleEntry(
                        "FX_REVAL_BREACH_TIERS",
                        "LOCK",
                        "汇率重估三档容忍与 T+5 补救期",
                        "FX_REVAL_BREACH 分三档：WARN_ONLY（超额≤50万且≤2%仅预警）、CURE_REQUIRED（超额比例≤5%，给予 T+5 工作日 cure_deadline 补救）、HARD_LOCK（超额>5%直接硬锁，UQMS-B017）；缺少当日汇率返回 UQMS-B016。",
                        List.of("汇率", "重估", "fx", "fx_reval_breach", "t+5", "cure_deadline", "三档", "容忍", "warn_only", "hard_lock", "b016", "b017"),
                        List.of("/alerts", "/lifecycle", "/preflight"),
                        List.of("UQMS-B016", "UQMS-B017"),
                        List.of(),
                        "FxRevalService / UqmsErrorCode.B016 / B017"
                ),
                new RuleEntry(
                        "JUDICIAL_LOCK_STRICT",
                        "LOCK",
                        "司法冻结禁止人工解锁",
                        "JUDICIAL（司法冻结）属于最高级别刚性锁源，严禁普通人工解锁，强行解锁返回 UQMS-B008（HTTP 409）。",
                        List.of("司法", "judicial", "解锁", "b008"),
                        List.of("/lifecycle", "/approval"),
                        List.of("UQMS-B008"),
                        List.of(),
                        "LockBucketService / UqmsErrorCode.B008"
                ),
                new RuleEntry(
                        "CP_HARD_BLOCK",
                        "CP_REVIEW",
                        "CP 批复前置条件硬闸门",
                        "CpGateService 优先级 order=10 置于余额校验之前。区分批复级（quota_id IS NULL，拦其下全部额度）与额度级（单笔级只拦自身）；PRE_DISBURSEMENT 未满足且未豁免触发 CP_HARD_BLOCK 硬阻断，POST_DISBURSEMENT 逾期受配置控制（默认 WARN 可切 BLOCK）。",
                        List.of("cp", "cp_hard_block", "前置条件", "批复级", "额度级", "硬拦截", "豁免", "pre_disbursement", "post_disbursement", "b023"),
                        List.of("/preflight", "/approval", "/rules"),
                        List.of("UQMS-B023"),
                        List.of(),
                        "CpGateService"
                ),
                new RuleEntry(
                        "MAKER_CHECKER_REVIEW",
                        "CP_REVIEW",
                        "Maker ≠ Checker 运维双人复核",
                        "调剂（ADJUST）、解冻（UNFREEZE）、差错调账（RECON_RESOLVE）、白名单（WHITELIST）与补录（BACKFILL）强制经办与复核分离（Maker ≠ Checker）；WHITELIST 或 requiresReview=true 的策略变更一律路由至复核队列，不直接生效。",
                        List.of("maker", "checker", "复核", "双人", "白名单", "whitelist", "解冻", "unfreeze", "调账", "补录", "backfill", "approval", "强弱控"),
                        List.of("/approval", "/rules", "/recon"),
                        List.of(),
                        List.of("WHITELIST_TEMP_BYPASS"),
                        "ApprovalActionService / ControlRulePolicyService"
                ),
                new RuleEntry(
                        "DATA_REALM_BOUNDARY",
                        "BOUNDARY",
                        "STORY / SIM 数据域隔离与平台定位边界",
                        "STORY 为主账本，SIM / DEMO_ 为演练数据，试算与预警默认隔离 SIM 仅在 includeDemo=true 时合并。额度管理中心只做批复要素承接与占用管控：不产生授信、不管押品、只做额度预警；AI 全链路 sideEffect=false。",
                        List.of("story", "sim", "demo", "演练", "数据域", "隔离", "定位", "边界", "产生授信", "sideeffect", "预警"),
                        List.of("/alerts", "/query", "/rules"),
                        List.of(),
                        List.of("USAGE_RATE_WARN", "USAGE_RATE_CRITICAL"),
                        "FusionCreditCenterService"
                ),
                new RuleEntry(
                        "COMMON_ERROR_CODES",
                        "ERROR_CODE",
                        "高频业务与系统错误码速查",
                        "B001 参数非法(400) | B002 资源不存在(404) | B003 状态不允许(409) | B004 可用额不足(409) | B005 上级池不足(409) | B006 不在有效期(409) | B007 冻结锁定(423) | B008 司法不可解(409) | B010 重复提交(409) | B012 非循环限制(422) | B020 非低风险缓释拒绝(409) | B023 规则拦截(409) | B024 乐观锁冲突(409) | S003 分布式锁超时(503)。",
                        List.of("错误码", "error", "uqms-", "s003", "b001", "b002", "b003", "b004", "b010", "b024", "409", "423", "503"),
                        List.of("/preflight", "/recon", "/alerts"),
                        List.of("UQMS-B001", "UQMS-B002", "UQMS-B003", "UQMS-B004", "UQMS-B005", "UQMS-B006", "UQMS-B007", "UQMS-B008", "UQMS-B010", "UQMS-B012", "UQMS-B020", "UQMS-B023", "UQMS-B024", "UQMS-S003"),
                        List.of(),
                        "UqmsErrorCode"
                )
        );
    }

    private record LivePolicySnapshot(String source, Map<String, ControlRulePolicy> byCode) {
    }

    private record RuleEntry(
            String code,
            String module,
            String title,
            String summary,
            List<String> keywords,
            List<String> routes,
            List<String> errorCodes,
            List<String> policyCodes,
            String sourceRef
    ) {
    }

    private record ScoredRule(RuleEntry entry, int score, String livePolicyNote) {
        Map<String, Object> toViewMap(String policySource) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", entry.code);
            m.put("module", entry.module);
            m.put("title", entry.title);
            m.put("summary", entry.summary);
            m.put("errorCodes", entry.errorCodes);
            m.put("policyCodes", entry.policyCodes);
            m.put("sourceRef", entry.sourceRef);
            m.put("source", livePolicyNote != null ? SOURCE_LIVE_POLICY : SOURCE_STATIC_BASELINE);
            if (livePolicyNote != null) {
                m.put("livePolicy", livePolicyNote);
            }
            m.put("score", score);
            return m;
        }
    }
}
