package com.bank.creditquota.service;

import com.bank.creditquota.dto.AiDraftReviewResponseDTO.DraftSectionDTO;
import com.bank.creditquota.dto.AiFactDTO;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 确定性 5 段审查意见草稿兜底模板（严格基于事实包与测算快照填充，绝不编造数字）。
 */
public final class AiDraftTemplates {

    public static final String WATERMARK = "AI 审查意见草稿 · 仅供复核参考，需经办/审查人签批确认";

    public static final String TYPE_MONITORING = "monitoring";
    public static final String TYPE_WARNING = "warning";
    public static final String TYPE_SCENARIO = "scenario";

    public static final String SEC_1 = "一、结论建议";
    public static final String SEC_2 = "二、核心指标核对";
    public static final String SEC_3 = "三、主要风险与预警点";
    public static final String SEC_4 = "四、缓释及后续动作";
    public static final String SEC_5 = "五、数据依据与时点";

    private AiDraftTemplates() {
    }

    public static String normalizeTemplateType(String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return TYPE_MONITORING;
        }
        String normalized = rawType.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case TYPE_WARNING -> TYPE_WARNING;
            case TYPE_SCENARIO -> TYPE_SCENARIO;
            default -> TYPE_MONITORING;
        };
    }

    public static String templateLabel(String templateType) {
        return switch (normalizeTemplateType(templateType)) {
            case TYPE_WARNING -> "预警处置建议";
            case TYPE_SCENARIO -> "额度调整测算";
            default -> "授信定期监测";
        };
    }

    /**
     * 按模板类型构建 5 段确定性草稿章节。
     */
    public static List<DraftSectionDTO> buildFallbackSections(
            String templateType,
            String customerId,
            List<AiFactDTO> facts,
            Map<String, Object> scenarioSnapshot,
            String analysisContext,
            String snapshotAt) {
        String type = normalizeTemplateType(templateType);
        Map<String, AiFactDTO> factMap = toFactMap(facts);

        String scope = (customerId != null && !customerId.isBlank())
                ? "客户 " + customerId.trim()
                : "全行授信组合";

        String total = val(factMap, "total_quota");
        String used = val(factMap, "used_quota");
        String available = val(factMap, "available_quota");
        String usageRate = val(factMap, "usage_rate");
        String warningCount = val(factMap, "warning_count");
        String headroom80 = val(factMap, "headroom_80");
        String headroom60 = val(factMap, "headroom_60");

        String conclusion;
        String risks;
        String actions;

        if (TYPE_WARNING.equals(type)) {
            conclusion = scope + "当前存量未处置/处置中预警 " + warningCount + "，整体额度使用率为 " + usageRate
                    + "。建议立即开展预警核查与风险分级处置，确认是否需要采取缓释或压降措施（本草稿仅供复核参考）。";
            risks = "1. 当前存量预警 " + warningCount + "，距 80% 预警线余量 " + headroom80 + "；\n"
                    + "2. 可用额度 " + available + "，需重点排查集中到期与担保覆盖变化。";
            actions = "1. 核实预警触发原因与底层交易背景：[待人工补充]；\n"
                    + "2. 明确限期压降、冻结或补充担保等管控措施及责任人：[待人工补充]；\n"
                    + "3. 经办及审查人确认后，在正式审批流中提交处置意见。";
        } else if (TYPE_SCENARIO.equals(type)) {
            String scenarioSummary = buildScenarioSummary(scenarioSnapshot);
            conclusion = "基于沙箱测算快照（未写入真实台账），针对" + scope + "的额度调整方案建议复核："
                    + scenarioSummary + " 请审查人结合风险偏好与审批权限审慎签批。";
            risks = "1. 基准口径授信总额 " + total + "、已用额度 " + used + "、使用率 " + usageRate + "；\n"
                    + "2. 沙箱测算结果仅作压力评估，需关注调整后是否突破 80% 预警线或出现超额占用风险。";
            actions = "1. 核验本次调整对应的授信批复与担保方案变更依据：[待人工补充]；\n"
                    + "2. 若涉及超限或高水位，明确配套压降计划与复检周期：[待人工补充]；\n"
                    + "3. 确认测算假设无误后，再通过正式流程发起额度调整申请。";
        } else {
            conclusion = scope + "定期监测显示：当前授信总额 " + total + "，已用额度 " + used
                    + "，可用额度 " + available + "，整体使用率 " + usageRate
                    + "。建议按既定贷后监测频率持续跟踪（本草稿仅供复核参考）。";
            risks = "1. 当前存量预警 " + warningCount + "；\n"
                    + "2. 距 60% 关注线余量 " + headroom60 + "，距 80% 预警线余量 " + headroom80 + "。";
            actions = "1. 结合客户最新经营与财务报送情况补充定性判断：[待人工补充]；\n"
                    + "2. 确认下一周期监测频率与重点关注项：[待人工补充]；\n"
                    + "3. 经办及审查人复核确认后归档监测意见。";
        }

        StringBuilder metrics = new StringBuilder();
        metrics.append("- 授信总额：").append(total).append("\n")
                .append("- 已用额度：").append(used).append("\n")
                .append("- 可用额度：").append(available).append("\n")
                .append("- 额度使用率：").append(usageRate).append("\n")
                .append("- 存量预警数：").append(warningCount).append("\n")
                .append("- 距 80% 预警线余量：").append(headroom80);
        if (TYPE_SCENARIO.equals(type) && scenarioSnapshot != null && !scenarioSnapshot.isEmpty()) {
            metrics.append("\n- 测算快照摘录：").append(buildScenarioSummary(scenarioSnapshot));
        }
        if (analysisContext != null && !analysisContext.isBlank()) {
            metrics.append("\n- 参考上下文：").append(analysisContext.trim());
        }

        String basis = "数据口径：UQMS 只读事实包（AiFactsBuilder），快照时点："
                + (snapshotAt != null && !snapshotAt.isBlank() ? snapshotAt : "当前只读快照")
                + "；模板类型：" + templateLabel(type) + "（" + type + "）。"
                + "本草稿由系统确定性模板生成，未执行任何写库或审批提交操作（sideEffect=false）。";

        List<DraftSectionDTO> sections = new ArrayList<>();
        sections.add(DraftSectionDTO.builder().title(SEC_1).content(conclusion).build());
        sections.add(DraftSectionDTO.builder().title(SEC_2).content(metrics.toString()).build());
        sections.add(DraftSectionDTO.builder().title(SEC_3).content(risks).build());
        sections.add(DraftSectionDTO.builder().title(SEC_4).content(actions).build());
        sections.add(DraftSectionDTO.builder().title(SEC_5).content(basis).build());
        return sections;
    }

    public static String joinSections(List<DraftSectionDTO> sections) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sections.size(); i++) {
            DraftSectionDTO s = sections.get(i);
            if (i > 0) {
                sb.append("\n\n");
            }
            sb.append(s.getTitle()).append("\n").append(s.getContent());
        }
        return sb.toString();
    }

    private static Map<String, AiFactDTO> toFactMap(List<AiFactDTO> facts) {
        Map<String, AiFactDTO> map = new LinkedHashMap<>();
        if (facts == null) {
            return map;
        }
        for (AiFactDTO fact : facts) {
            if (fact != null && fact.getId() != null) {
                map.put(fact.getId(), fact);
            }
        }
        return map;
    }

    private static String val(Map<String, AiFactDTO> map, String id) {
        AiFactDTO fact = map.get(id);
        return (fact != null && fact.getDisplayValue() != null && !fact.getDisplayValue().isBlank())
                ? fact.getDisplayValue()
                : "未查询";
    }

    private static String buildScenarioSummary(Map<String, Object> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) {
            return "未提供测算快照明细（请补充测算参数后复核）。";
        }
        List<String> parts = new ArrayList<>();
        appendField(parts, snapshot, "totalQuota", "测算总额");
        appendField(parts, snapshot, "usedQuota", "测算已用");
        appendField(parts, snapshot, "availableQuota", "测算可用");
        appendField(parts, snapshot, "usageRate", "测算使用率");
        appendField(parts, snapshot, "waterline", "风险水位");
        if (snapshot.containsKey("overLimit")) {
            boolean over = Boolean.TRUE.equals(snapshot.get("overLimit"));
            parts.add(over ? "存在超额占用风险" : "未超额");
        }
        if (parts.isEmpty()) {
            return "已附带沙箱测算快照（字段：" + String.join("、", snapshot.keySet()) + "）。";
        }
        return String.join("，", parts) + "。";
    }

    private static void appendField(List<String> parts, Map<String, Object> map, String key, String label) {
        Object val = map.get(key);
        if (val != null && !String.valueOf(val).isBlank()) {
            parts.add(label + " " + val);
        }
    }
}
