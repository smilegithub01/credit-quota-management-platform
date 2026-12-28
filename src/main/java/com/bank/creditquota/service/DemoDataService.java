package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.JwtUtil;
import com.bank.creditquota.dto.DemoGenerateRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.CreditApplication;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GroupRelationship;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.mapper.CreditApplicationMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GroupRelationshipMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.bank.creditquota.report.ReportMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * 演示数据服务（业务系统模拟器）。
 *
 * <p>所有造数都通过真实 HTTP 接口完成（占额/释放/预占/撤销预占/冻结/解冻/调整/
 * 启停/集团分配），不在模拟器里直接改额度余额——保证演示链路与生产一致。
 * 依赖前置状态的动作（释放、撤销预占、解冻、启用）会先自动造出前置流水，
 * 全部动作成对执行，结束时额度状态回到原状，重置可精确回滚。</p>
 */
@Service
public class DemoDataService {

    private static final Logger log = LoggerFactory.getLogger(DemoDataService.class);

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final BigDecimal MIN_EVENT_AMOUNT = new BigDecimal("50000");
    private static final BigDecimal TEN_THOUSAND = new BigDecimal("10000");
    /** 集团分配造出来的额度类型前缀，重置时据此清理 */
    private static final String DEMO_GROUP_PREFIX = "DEMO_GRP_";
    /** 全链路造数：申请号前缀，重置时据此清理 */
    private static final String DEMO_APP_PREFIX = "DEMOAPP_";

    /** 5 类典型户原地映射定义（不改总额/已用，不破坏 generate/reset，不污染 SIM_ 隔离数据） */
    public static final String ARCHETYPE_NORMAL_REVOLVING = "NORMAL_REVOLVING";
    public static final String ARCHETYPE_NON_REVOLVING_PROJECT = "NON_REVOLVING_PROJECT";
    public static final String ARCHETYPE_LOW_RISK_MITIGANT = "LOW_RISK_MITIGANT";
    public static final String ARCHETYPE_LIMIT_REDUCTION_LOCKED = "LIMIT_REDUCTION_LOCKED";
    public static final String ARCHETYPE_MULTI_SOURCE_LOCKED = "MULTI_SOURCE_LOCKED";

    public static final List<String[]> ARCHETYPE_DEFS = List.of(
            new String[]{ARCHETYPE_NORMAL_REVOLVING, "正常循环户", "循环授信、无超占与冻结锁死，用于验收常规预检放行与还款恢复额度", "TC-01"},
            new String[]{ARCHETYPE_NON_REVOLVING_PROJECT, "非循环项目贷户", "NON_REVOLVING/项目贷，用于验收 REPAY 不恢复可用额 vs 放款前 RELEASE/EXPIRE_RELEASE 恢复", "TC-09"},
            new String[]{ARCHETYPE_LOW_RISK_MITIGANT, "低风险缓释抵扣户", "含保证金/低风险缓释抵扣要素，用于验收缓释抵扣、总量守卫与最低保证金比例", "TC-02/TC-04/TC-05/TC-06"},
            new String[]{ARCHETYPE_LIMIT_REDUCTION_LOCKED, "减额超占锁死户", "已占 >= 总额或存在超限缺口，用于验收 LIMIT_REDUCTION_LOCK 锁死与压降前禁止解锁", "TC-12"},
            new String[]{ARCHETYPE_MULTI_SOURCE_LOCKED, "多源冻结锁桶户", "FROZEN 状态或存在冻结额，用于验收多源锁桶各解各的锁与全清零后恢复", "TC-13"}
    );

    /** 全部可造数接口 */
    public static final List<String> ALL_ACTIONS = List.of(
            "OCCUPY", "RELEASE", "PRE_OCCUPY", "CANCEL_PRE_OCCUPY",
            "FREEZE", "UNFREEZE", "ADJUST", "DISABLE", "ENABLE", "DISTRIBUTE", "FULL_CHAIN");

    /** 动作 → 接口路径 + 说明，供前端展示（11 项，Map.of 最多 10 对，故用 Map.ofEntries） */
    private static final Map<String, String[]> ACTION_META = Map.ofEntries(
            Map.entry("OCCUPY", new String[]{"/occupy", "占用额度"}),
            Map.entry("RELEASE", new String[]{"/release", "释放额度"}),
            Map.entry("PRE_OCCUPY", new String[]{"/pre-occupy", "预占额度"}),
            Map.entry("CANCEL_PRE_OCCUPY", new String[]{"/cancel-pre-occupy", "撤销预占"}),
            Map.entry("FREEZE", new String[]{"/freeze", "冻结额度"}),
            Map.entry("UNFREEZE", new String[]{"/unfreeze", "解冻额度"}),
            Map.entry("ADJUST", new String[]{"/adjust", "调整额度"}),
            Map.entry("DISABLE", new String[]{"/disable", "停用额度"}),
            Map.entry("ENABLE", new String[]{"/enable", "启用额度"}),
            Map.entry("DISTRIBUTE", new String[]{"/distribute", "集团额度分配"}),
            Map.entry("FULL_CHAIN", new String[]{"/full-chain", "全链路(客户→集团→额度→批复→占额)"})
    );

    private static final Map<String, String> REF_PREFIX = Map.of(
            "LOAN_SYS", "LOAN", "CARD_SYS", "ACPT", "TRADE_SYS", "TRAD",
            "GUARANTEE_SYS", "GUAR", "CORE_SYS", "CORE", "DEMO", "DEMO"
    );

    @Value("${server.port:8080}")
    private int serverPort;

    @Value("${app.demo.self-base-url:}")
    private String selfBaseUrl;

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired
    private CustomerInfoMapper customerInfoMapper;

    @Autowired
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Autowired
    private AuthService authService;

    @Autowired
    private CreditApplicationMapper creditApplicationMapper;

    @Autowired
    private GroupRelationshipMapper groupRelationshipMapper;

    private final RestTemplate restTemplate = createRestTemplate();

    // ==================== 对外能力 ====================

    /** 演示数据现状 + 额度占用概览 + 接口清单 */
    public Map<String, Object> status() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("demoEvents", quotaUsageDetailMapper.countByCreatedBy(ReportMetrics.DEMO_CREATED_BY));

        List<Map<String, Object>> bySystem = new ArrayList<>();
        for (Map<String, Object> row : quotaUsageDetailMapper.selectSummaryByBusinessSystem()) {
            String code = row.get("businessSystem") == null ? null : String.valueOf(row.get("businessSystem"));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", code);
            item.put("label", ReportMetrics.labelOfBusinessSystem(code));
            item.put("eventCount", toNumber(row.get("eventCount")));
            item.put("occupyAmount", toDecimal(row.get("occupyAmount")));
            bySystem.add(item);
        }
        result.put("bySystem", bySystem);

        // 按交易类型统计，便于确认每个接口都造到了
        List<Map<String, Object>> byAction = new ArrayList<>();
        for (Map<String, Object> row : quotaUsageDetailMapper.countByTransactionType()) {
            Map<String, Object> item = new LinkedHashMap<>();
            String type = String.valueOf(row.get("transactionType"));
            item.put("type", type);
            item.put("count", toNumber(row.get("cnt")));
            byAction.add(item);
        }
        result.put("byAction", byAction);

        Map<String, String> customerNames = customerNameMap();
        List<Map<String, Object>> quotas = new ArrayList<>();
        List<CreditQuota> ledger = creditQuotaMapper.selectAll();
        var scope = CanonicalTotalService.scope(ledger, java.time.LocalDate.now());
        for (CreditQuota quota : ledger) {
            Map<String, Object> item = new LinkedHashMap<>();
            var balance = QuotaBalanceCalculator.calculate(quota, scope.date());
            BigDecimal total = balance.limit();
            BigDecimal used = balance.exposureOccupied();
            item.put("exclusionReason", scope.exclusionReason(quota));
            item.put("includedInTotal", scope.exclusionReason(quota) == null);
            item.put("quotaId", quota.getQuotaId());
            item.put("customerId", quota.getCustomerId());
            item.put("customerName", customerNames.getOrDefault(quota.getCustomerId(), quota.getCustomerId()));
            item.put("quotaType", quota.getQuotaType());
            item.put("quotaSubtype", quota.getQuotaSubtype());
            item.put("quotaLevel", quota.getQuotaLevel());
            item.put("quotaStatus", quota.getQuotaStatus());
            item.put("totalQuota", total);
            item.put("usedQuota", used);
            item.put("availableQuota", balance.available());
            item.put("frozenQuota", balance.frozenOccupied());
            boolean overLimit = ReportMetrics.isOverLimit(used, total);
            item.put("usageRate", ReportMetrics.usageRate(used, total));
            item.put("overLimit", overLimit);
            String[] archetype = classifyArchetype(quota, total, used, overLimit);
            item.put("archetypeCode", archetype[0]);
            item.put("archetypeTag", archetype[1]);
            item.put("archetypeDesc", archetype[2]);
            item.put("archetypeScenario", archetype[3]);
            item.put("revolvingType", blankToDefault(quota.getRevolvingType(), "REVOLVING"));
            item.put("mitigantMode", blankToDefault(quota.getMitigantMode(), "PER_CONTRACT"));
            item.put("riskCategory", blankToDefault(quota.getRiskCategory(), "EXPOSURE"));
            quotas.add(item);
        }
        result.put("quotas", quotas);
        result.put("archetypes", buildArchetypeSummary(quotas));

        List<Map<String, Object>> systems = new ArrayList<>();
        ReportMetrics.BUSINESS_SYSTEM_LABELS.forEach((code, label) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", code);
            item.put("label", label);
            systems.add(item);
        });
        result.put("businessSystems", systems);

        List<Map<String, Object>> actions = new ArrayList<>();
        for (String action : ALL_ACTIONS) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", action);
            item.put("path", "/api/v1/quotas/{id}" + ACTION_META.get(action)[0]);
            item.put("label", ACTION_META.get(action)[1]);
            actions.add(item);
        }
        result.put("actions", actions);
        return result;
    }

    /** 造数：逐笔调用真实接口，覆盖所选动作 */
    public Map<String, Object> generate(DemoGenerateRequestDTO req) {
        DemoGenerateRequestDTO param = req == null ? new DemoGenerateRequestDTO() : req;
        int eventCount = clamp(param.getEventCount() == null ? 40 : param.getEventCount(), 1, 300);
        int days = clamp(param.getDays() == null ? 14 : param.getDays(), 1, 180);
        int quotaCount = clamp(param.getQuotaCount() == null ? 4 : param.getQuotaCount(), 1, 20);

        List<String> actions = normalizeActions(param.getActions());
        int perAction = Math.max(1, eventCount / actions.size());

        List<CreditQuota> quotas = pickQuotas(param.getQuotaIds(), quotaCount);
        if (quotas.isEmpty()) {
            throw new BusinessException("没有可用的额度，请先在额度管理中登记并激活额度");
        }

        List<String> systems = new ArrayList<>();
        if (param.getBusinessSystems() != null && !param.getBusinessSystems().isEmpty()) {
            for (String code : param.getBusinessSystems()) {
                if (ReportMetrics.BUSINESS_SYSTEM_LABELS.containsKey(code)) {
                    systems.add(code);
                }
            }
        }
        if (systems.isEmpty()) {
            systems.addAll(ReportMetrics.demoBusinessSystems());
        }

        Random rnd = param.getSeed() == null ? new Random() : new Random(param.getSeed());
        String token = JwtUtil.generate("demo-bot", List.of("ADMIN"), authService.getSecret(), 600);

        LocalDateTime end = LocalDateTime.now();
        LocalDateTime start = end.minusDays(days);
        long spanSeconds = Math.max(1, Duration.between(start, end).getSeconds());
        String runTag = String.valueOf(System.currentTimeMillis() % 100000);

        Map<String, int[]> actionCounts = new LinkedHashMap<>();
        for (String action : actions) {
            actionCounts.put(action, new int[2]); // [0]=成功 [1]=失败
        }
        int occupied = 0;
        int released = 0;
        BigDecimal occupyAmount = BigDecimal.ZERO;
        BigDecimal releaseAmount = BigDecimal.ZERO;
        List<String> failureMessages = new ArrayList<>();
        long begunAt = System.currentTimeMillis();
        int seq = 0;

        for (String action : actions) {
            for (int i = 0; i < perAction; i++) {
                seq++;
                String system = systems.get(rnd.nextInt(systems.size()));
                String bizType = ReportMetrics.BUSINESS_SYSTEM_DEFAULT_TYPE.getOrDefault(system, "CREDIT");
                CreditQuota quota = quotas.get(rnd.nextInt(quotas.size()));
                BigDecimal amount = randomAmount(quota, rnd);
                LocalDateTime occurredAt = start.plusSeconds((long) (rnd.nextDouble() * spanSeconds));
                String refNo = REF_PREFIX.getOrDefault(system, "BIZ") + "-" + action.substring(0, 3)
                        + "-" + occurredAt.format(DATE_FMT) + "-" + runTag + String.format("%03d", seq);

                Map<String, Object> body = baseBody(quota, amount, refNo, system, bizType);
                boolean ok = false;

                switch (action) {
                    case "OCCUPY": {
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "occupy", body, token);
                        ok = success(resp);
                        if (ok) {
                            occupied++;
                            occupyAmount = occupyAmount.add(amount);
                            backfillTime(refNo, ReportMetrics.TX_OCCUPY, occurredAt);
                        } else {
                            addFailure(failureMessages, "占用失败(" + refNo + ")：" + message(resp));
                        }
                        break;
                    }
                    case "RELEASE": {
                        // 先真实占用，再释放其中一部分——保证释放动作有可释放的额度
                        QuotaResponseDTO first = postQuotaAction(quota.getQuotaId(), "occupy", body, token);
                        if (!success(first)) {
                            addFailure(failureMessages, "释放前置占用失败(" + refNo + ")：" + message(first));
                            break;
                        }
                        occupied++;
                        occupyAmount = occupyAmount.add(amount);
                        backfillTime(refNo, ReportMetrics.TX_OCCUPY, occurredAt);
                        String releaseRef = refNo + "R";
                        BigDecimal releaseAmt = amount.multiply(BigDecimal.valueOf(40 + rnd.nextInt(61)))
                                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                                .divide(TEN_THOUSAND, 0, RoundingMode.HALF_UP).multiply(TEN_THOUSAND);
                        if (releaseAmt.signum() == 0) {
                            releaseAmt = amount;
                        }
                        Map<String, Object> releaseBody = baseBody(quota, releaseAmt, releaseRef, system, bizType);
                        releaseBody.put("remarks", "演示数据 · 还款释放");
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "release", releaseBody, token);
                        ok = success(resp);
                        if (ok) {
                            released++;
                            releaseAmount = releaseAmount.add(releaseAmt);
                            backfillTime(releaseRef, ReportMetrics.TX_RELEASE,
                                    occurredAt.plusMinutes(5 + rnd.nextInt(60)));
                        } else {
                            addFailure(failureMessages, "释放失败(" + releaseRef + ")：" + message(resp));
                        }
                        break;
                    }
                    case "PRE_OCCUPY":
                    case "CANCEL_PRE_OCCUPY": {
                        // 预占与撤销成对，净冻结为 0
                        QuotaResponseDTO first = postQuotaAction(quota.getQuotaId(), "pre-occupy", body, token);
                        if (!success(first)) {
                            addFailure(failureMessages, "预占失败(" + refNo + ")：" + message(first));
                            break;
                        }
                        backfillTime(refNo, ReportMetrics.TX_PRE_OCCUPY, occurredAt);
                        String cancelRef = refNo + "C";
                        Map<String, Object> cancelBody = baseBody(quota, amount, cancelRef, system, bizType);
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "cancel-pre-occupy", cancelBody, token);
                        ok = success(resp);
                        if (ok) {
                            backfillTime(cancelRef, ReportMetrics.TX_CANCEL_PRE_OCCUPY,
                                    occurredAt.plusMinutes(10 + rnd.nextInt(120)));
                        } else {
                            addFailure(failureMessages, "撤销预占失败(" + cancelRef + ")：" + message(resp));
                        }
                        break;
                    }
                    case "FREEZE":
                    case "UNFREEZE": {
                        QuotaResponseDTO first = postQuotaAction(quota.getQuotaId(), "freeze", body, token);
                        if (!success(first)) {
                            addFailure(failureMessages, "冻结失败(" + refNo + ")：" + message(first));
                            break;
                        }
                        backfillTime(refNo, ReportMetrics.TX_FREEZE, occurredAt);
                        String unfreezeRef = refNo + "U";
                        Map<String, Object> unfreezeBody = baseBody(quota, amount, unfreezeRef, system, bizType);
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "unfreeze", unfreezeBody, token);
                        ok = success(resp);
                        if (ok) {
                            backfillTime(unfreezeRef, ReportMetrics.TX_UNFREEZE,
                                    occurredAt.plusMinutes(10 + rnd.nextInt(180)));
                        } else {
                            addFailure(failureMessages, "解冻失败(" + unfreezeRef + ")：" + message(resp));
                        }
                        break;
                    }
                    case "ADJUST": {
                        // 先加后减，净总额度不变，但两条调整流水都真实落库
                        QuotaResponseDTO first = postQuotaAction(quota.getQuotaId(), "adjust", body, token);
                        if (!success(first)) {
                            addFailure(failureMessages, "调整失败(" + refNo + ")：" + message(first));
                            break;
                        }
                        backfillTime(refNo, ReportMetrics.TX_ADJUST, occurredAt);
                        String revertRef = refNo + "A";
                        Map<String, Object> revertBody = baseBody(quota, amount.negate(), revertRef, system, bizType);
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "adjust", revertBody, token);
                        ok = success(resp);
                        if (ok) {
                            backfillTime(revertRef, ReportMetrics.TX_ADJUST,
                                    occurredAt.plusMinutes(10 + rnd.nextInt(120)));
                        } else {
                            addFailure(failureMessages, "调整回滚失败(" + revertRef + ")：" + message(resp));
                        }
                        break;
                    }
                    case "DISABLE":
                    case "ENABLE": {
                        QuotaResponseDTO first = postQuotaAction(quota.getQuotaId(), "disable", body, token);
                        if (!success(first)) {
                            addFailure(failureMessages, "停用失败(" + refNo + ")：" + message(first));
                            break;
                        }
                        backfillTime(refNo, "DISABLE", occurredAt);
                        String enableRef = refNo + "E";
                        Map<String, Object> enableBody = baseBody(quota, BigDecimal.ZERO, enableRef, system, bizType);
                        QuotaResponseDTO resp = postQuotaAction(quota.getQuotaId(), "enable", enableBody, token);
                        ok = success(resp);
                        if (ok) {
                            backfillTime(enableRef, "ENABLE", occurredAt.plusMinutes(5 + rnd.nextInt(60)));
                        } else {
                            addFailure(failureMessages, "启用失败(" + enableRef + ")：" + message(resp));
                        }
                        break;
                    }
                    case "DISTRIBUTE": {
                        ok = generateDistribution(quota, amount, refNo, system, bizType,
                                occurredAt, runTag, rnd, token, failureMessages);
                        break;
                    }
                    case "FULL_CHAIN": {
                        ok = generateFullChain(runTag, seq, system, bizType, occurredAt,
                                token, failureMessages);
                        if (ok) {
                            occupied++; // 全链路内部会逐层占额，这里只记一组成功
                        }
                        break;
                    }
                    default:
                        addFailure(failureMessages, "未知动作：" + action);
                }

                if (ok) {
                    actionCounts.get(action)[0]++;
                } else {
                    actionCounts.get(action)[1]++;
                }
            }
        }

        List<Map<String, Object>> actionResults = new ArrayList<>();
        actionCounts.forEach((action, counts) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", action);
            item.put("label", ACTION_META.get(action)[1]);
            item.put("success", counts[0]);
            item.put("failed", counts[1]);
            actionResults.add(item);
        });

        int totalFailed = actionCounts.values().stream().mapToInt(c -> c[1]).sum();
        int totalSuccess = actionCounts.values().stream().mapToInt(c -> c[0]).sum();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", totalSuccess > 0);
        result.put("requestedEvents", eventCount);
        result.put("actions", actions);
        result.put("actionResults", actionResults);
        result.put("occupiedEvents", occupied);
        result.put("releasedEvents", released);
        result.put("failedEvents", totalFailed);
        result.put("occupyAmount", occupyAmount);
        result.put("releaseAmount", releaseAmount);
        result.put("windowDays", days);
        result.put("quotaCount", quotas.size());
        result.put("failureMessages", failureMessages);
        result.put("elapsedMs", System.currentTimeMillis() - begunAt);
        result.put("message", totalSuccess > 0
                ? "已通过真实接口完成 " + totalSuccess + " 组操作，覆盖 " + actionCounts.size() + " 类接口（失败 " + totalFailed + "）"
                : "本次没有产生流水，请检查额度是否激活、可用额度是否充足");
        log.info("演示造数完成：actions={}, perAction={}, success={}, failed={}", actions, perAction, totalSuccess, totalFailed);
        return result;
    }

    /** 重置：回滚演示数据对所有额度的净影响，并删除演示额度与流水 */
    public Map<String, Object> reset() {
        long before = quotaUsageDetailMapper.countByCreatedBy(ReportMetrics.DEMO_CREATED_BY);
        List<Map<String, Object>> netRows = quotaUsageDetailMapper.selectNetOccupiedByQuota(ReportMetrics.DEMO_CREATED_BY);

        int rolledBack = 0;
        BigDecimal rolledBackAmount = BigDecimal.ZERO;
        for (Map<String, Object> row : netRows) {
            Long quotaId = row.get("quotaId") == null ? null : ((Number) row.get("quotaId")).longValue();
            if (quotaId == null) {
                continue;
            }
            BigDecimal netUsed = toDecimal(row.get("netAmount"));
            BigDecimal netFrozen = toDecimal(row.get("netFrozen"));
            BigDecimal netAdjust = toDecimal(row.get("netAdjust"));
            if (netUsed.signum() != 0) {
                creditQuotaMapper.adjustUsedQuota(quotaId, netUsed.negate());
            }
            if (netFrozen.signum() != 0) {
                creditQuotaMapper.adjustFrozenQuota(quotaId, netFrozen.negate());
            }
            if (netAdjust.signum() != 0) {
                creditQuotaMapper.adjustTotalQuota(quotaId, netAdjust.negate());
            }
            // 停用后启用失败时，恢复为 ACTIVE
            if (toNumber(row.get("wasDisabled")) > 0) {
                creditQuotaMapper.updateQuotaStatus(quotaId, "ACTIVE");
            }
            rolledBack++;
            rolledBackAmount = rolledBackAmount.add(netUsed);
        }

        int deletedQuotas = creditQuotaMapper.deleteByQuotaTypePrefix(DEMO_GROUP_PREFIX);
        // 批复清理两条路径取并集：先按 DEMOAPP_ 前缀删新数据，再按 created_by=DEMO 兜底删历史残留
        // （旧代码把前缀覆盖成 APP<ts><uuid>，只能靠 created_by 命中）。两条 DELETE 顺序执行，
        // 第二条删的是第一条执行后仍存在的行，故不会重复计数，直接相加即为实际删除总数。
        int deletedApps = creditApplicationMapper.deleteByApplicationIdPrefix(DEMO_APP_PREFIX);
        deletedApps += creditApplicationMapper.deleteByCreatedBy(ReportMetrics.DEMO_CREATED_BY);
        int deletedRelations = groupRelationshipMapper.deleteByCreatedBy(ReportMetrics.DEMO_CREATED_BY);
        int deleted = quotaUsageDetailMapper.deleteByCreatedBy(ReportMetrics.DEMO_CREATED_BY);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("demoEventsBefore", before);
        result.put("deletedEvents", deleted);
        result.put("rolledBackQuotas", rolledBack);
        result.put("rolledBackAmount", rolledBackAmount);
        result.put("deletedDemoQuotas", deletedQuotas);
        result.put("deletedDemoApplications", deletedApps);
        result.put("deletedDemoRelations", deletedRelations);
        result.put("message", before == 0 && deletedQuotas == 0 && deletedApps == 0
                ? "当前没有演示数据，无需重置"
                : "已删除 " + deleted + " 条流水、" + deletedQuotas + " 个演示额度、" + deletedApps
                  + " 笔批复、" + deletedRelations + " 条集团关系，并回滚 " + rolledBack + " 个额度的余额");
        log.info("演示数据重置：before={}, deleted={}, quotas={}, apps={}, relations={}, rolledBack={}",
                before, deleted, deletedQuotas, deletedApps, deletedRelations, rolledBack);
        return result;
    }

    // ==================== 内部实现 ====================

    /**
     * 全链路造数：模拟"客户同步 → 集团/成员关系 → 集团额度 → 客户额度 → 授信批复 → 业务额度 → 逐层占额"。
     * 每一步都走真实 HTTP 接口；额度间用 parent_quota_id 串联，批复用 approve_result=APPROVED 落库。
     */
    private boolean generateFullChain(String runTag, int seq, String system, String bizType,
                                      LocalDateTime occurredAt, String token,
                                      List<String> failureMessages) {
        List<CustomerInfo> customers = customerInfoMapper.selectAll();
        if (customers.size() < 2) {
            addFailure(failureMessages, "全链路造数至少需要两个客户（集团 + 成员）");
            return false;
        }

        String chainTag = runTag + String.format("%02d", seq % 100);
        String parentId = customers.get(0).getCustomerId();              // 集团客户
        String childId = customers.get(1).getCustomerId();               // 成员客户
        String dateTime = occurredAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));

        // 1) 集团关系：成员客户挂到集团客户下
        Map<String, Object> relationBody = new LinkedHashMap<>();
        relationBody.put("parentCustomerId", parentId);
        relationBody.put("childCustomerId", childId);
        relationBody.put("relationshipType", "CONTROL");
        relationBody.put("controlRatio", BigDecimal.valueOf(60 + (seq % 30)));
        relationBody.put("relationshipDesc", "演示数据 · 全链路集团关系");
        // effectiveDate 是 LocalDateTime，必须传 ISO 日期时间串；纯日期串会导致 Jackson 反序列化失败(HTTP 500)
        relationBody.put("effectiveDate", dateTime);
        relationBody.put("status", "ACTIVE");
        relationBody.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
        // 唯一键 uk_parent_child：已存在则跳过（不算失败），真实创建失败必须如实暴露
        List<GroupRelationship> existingRelations = groupRelationshipMapper.selectByParentCustomerId(parentId);
        boolean relationExists = existingRelations != null && existingRelations.stream()
                .anyMatch(g -> childId.equals(g.getChildCustomerId()));
        if (!relationExists) {
            GroupRelationship createdRelation = postJson(
                    baseUrl() + "/api/v1/customers/" + parentId + "/groups",
                    relationBody, token, GroupRelationship.class);
            if (createdRelation == null) {
                addFailure(failureMessages, "全链路集团关系创建失败(" + parentId + " -> " + childId + ")");
                return false;
            }
        }

        // 2) 集团额度（GROUP 层，无父额度）
        BigDecimal groupTotal = BigDecimal.valueOf(50000000L);
        String groupType = DEMO_GROUP_PREFIX + "G" + chainTag;
        CreditQuota groupQuota = createChainQuota(parentId, groupType, "演示集团额度",
                groupTotal, null, "GROUP", dateTime, occurredAt, token, failureMessages);
        if (groupQuota == null) {
            return false;
        }

        // 3) 客户额度（CUSTOMER 层，父=集团额度）
        BigDecimal custTotal = BigDecimal.valueOf(30000000L);
        String custType = DEMO_GROUP_PREFIX + "C" + chainTag;
        CreditQuota custQuota = createChainQuota(childId, custType, "演示客户额度",
                custTotal, groupQuota.getQuotaId(), "CUSTOMER", dateTime, occurredAt, token, failureMessages);
        if (custQuota == null) {
            return false;
        }

        // 4) 授信批复（APPROVED），作为业务额度的额度依据
        String appId = DEMO_APP_PREFIX + chainTag;
        Map<String, Object> appBody = new LinkedHashMap<>();
        appBody.put("applicationId", appId);
        appBody.put("customerId", childId);
        appBody.put("applicationType", "NEW");
        appBody.put("applicationAmount", custTotal);
        appBody.put("currency", "CNY");
        appBody.put("applicationPurpose", "演示数据 · 全链路授信批复");
        appBody.put("guaranteeMethod", "信用");
        appBody.put("termMonths", 12);
        // applicationDate 是 LocalDateTime，必须传 ISO 日期时间串，纯日期串会反序列化失败(HTTP 500)
        appBody.put("applicationDate", dateTime);
        appBody.put("status", "APPROVED");
        appBody.put("approveResult", "APPROVED");
        appBody.put("approveAdvice", "演示数据 · 同意授信");
        appBody.put("approveDate", dateTime);
        appBody.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
        CreditApplication createdApp = postJson(
                baseUrl() + "/api/v1/customers/" + childId + "/applications",
                appBody, token, CreditApplication.class);
        if (createdApp == null) {
            addFailure(failureMessages, "全链路授信批复创建失败(" + appId + ")");
            return false;
        }

        // 5) 业务额度（PRODUCT 层，父=客户额度），对应批复金额
        BigDecimal bizTotal = BigDecimal.valueOf(10000000L);
        String bizTypeCode = DEMO_GROUP_PREFIX + "B" + chainTag;
        CreditQuota bizQuota = createChainQuota(childId, bizTypeCode, "演示业务授信额度",
                bizTotal, custQuota.getQuotaId(), "PRODUCT", dateTime, occurredAt, token, failureMessages);
        if (bizQuota == null) {
            return false;
        }

        // 6) 一笔业务逐层占额：业务额度 → 客户额度 → 集团额度，同一业务单号串联
        BigDecimal occupyAmount = BigDecimal.valueOf(2000000L);
        String bizRef = "CHAIN-" + chainTag;
        boolean allOk = true;
        CreditQuota[] chain = {bizQuota, custQuota, groupQuota};
        String[] levels = {"业务额度", "客户额度", "集团额度"};
        for (int i = 0; i < chain.length; i++) {
            CreditQuota level = chain[i];
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("customerId", level.getCustomerId());
            body.put("quotaType", level.getQuotaType());
            body.put("amount", occupyAmount);
            body.put("referenceId", bizRef + "-" + levels[i]);
            body.put("businessSystem", system);
            body.put("businessType", bizType);
            body.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
            body.put("remarks", "演示数据 · 全链路穿透占额(" + levels[i] + ") · " + appId);
            QuotaResponseDTO resp = postQuotaAction(level.getQuotaId(), "occupy", body, token);
            if (!success(resp)) {
                addFailure(failureMessages, "全链路" + levels[i] + "占额失败：" + message(resp));
                allOk = false;
            } else {
                backfillTime(body.get("referenceId").toString(), ReportMetrics.TX_OCCUPY, occurredAt.plusMinutes(i));
            }
        }
        return allOk;
    }

    /** 全链路：创建一层额度并返回带 quotaId 的实体 */
    private CreditQuota createChainQuota(String customerId, String quotaType, String subtype,
                                         BigDecimal total, Long parentId, String level,
                                         String dateTime, LocalDateTime occurredAt, String token,
                                         List<String> failureMessages) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("quotaType", quotaType);
        body.put("quotaSubtype", subtype);
        body.put("totalQuota", total);
        body.put("usedQuota", BigDecimal.ZERO);
        body.put("frozenQuota", BigDecimal.ZERO);
        body.put("currency", "CNY");
        body.put("quotaLevel", level);
        body.put("parentQuotaId", parentId);
        body.put("effectiveDate", dateTime);
        body.put("expireDate", occurredAt.plusYears(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
        body.put("quotaStatus", "ACTIVE");
        body.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
        CreditQuota quota = postJson(baseUrl() + "/api/v1/customers/" + customerId + "/quotas",
                body, token, CreditQuota.class);
        if (quota == null || quota.getQuotaId() == null) {
            addFailure(failureMessages, "全链路创建" + level + "额度失败(" + quotaType + ")");
            return null;
        }
        return quota;
    }

    /** 集团分配：先建一个 DEMO 集团额度，再调 distribute 接口分给成员客户 */
    private boolean generateDistribution(CreditQuota parent, BigDecimal amount, String refNo,
                                         String system, String bizType, LocalDateTime occurredAt,
                                         String runTag, Random rnd, String token,
                                         List<String> failureMessages) {
        List<CustomerInfo> customers = customerInfoMapper.selectAll();
        if (customers.size() < 2) {
            addFailure(failureMessages, "集团分配需要至少两个客户");
            return false;
        }
        String parentId = parent.getCustomerId();
        String childId = customers.stream()
                .map(CustomerInfo::getCustomerId)
                .filter(id -> !id.equals(parentId))
                .findFirst().orElse(null);
        if (childId == null) {
            addFailure(failureMessages, "集团分配找不到成员客户");
            return false;
        }

        String groupType = DEMO_GROUP_PREFIX + runTag + String.format("%02d", rnd.nextInt(100));
        BigDecimal groupTotal = amount.multiply(BigDecimal.valueOf(3));
        Map<String, Object> groupBody = new LinkedHashMap<>();
        groupBody.put("quotaType", groupType);
        groupBody.put("quotaSubtype", "演示集团额度");
        groupBody.put("totalQuota", groupTotal);
        groupBody.put("usedQuota", BigDecimal.ZERO);
        groupBody.put("frozenQuota", BigDecimal.ZERO);
        groupBody.put("currency", "CNY");
        groupBody.put("quotaLevel", "GROUP");
        groupBody.put("effectiveDate", occurredAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
        groupBody.put("expireDate", occurredAt.plusYears(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));
        groupBody.put("quotaStatus", "ACTIVE");
        groupBody.put("createdBy", ReportMetrics.DEMO_CREATED_BY);

        String createUrl = baseUrl() + "/api/v1/customers/" + parentId + "/quotas";
        CreditQuota created = postJson(createUrl, groupBody, token, CreditQuota.class);
        if (created == null || created.getQuotaId() == null) {
            addFailure(failureMessages, "集团额度创建失败(" + groupType + ")");
            return false;
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", parentId);
        body.put("quotaType", groupType);
        body.put("amount", amount);
        body.put("referenceId", childId + "-" + refNo);
        body.put("businessSystem", system);
        body.put("businessType", bizType);
        body.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
        body.put("remarks", "演示数据 · 集团额度分配");
        QuotaResponseDTO resp = postQuotaAction(created.getQuotaId(), "distribute", body, token);
        boolean ok = success(resp);
        if (ok) {
            backfillTime(body.get("referenceId").toString(), ReportMetrics.TX_OCCUPY, occurredAt);
            backfillTime(body.get("referenceId").toString() + "-SUB", ReportMetrics.TX_OCCUPY, occurredAt.plusMinutes(1));
        } else {
            addFailure(failureMessages, "集团分配失败(" + groupType + ")：" + message(resp));
        }
        return ok;
    }

    private List<String> normalizeActions(List<String> actions) {
        List<String> result = new ArrayList<>();
        if (actions != null) {
            for (String action : actions) {
                if (action != null && ALL_ACTIONS.contains(action.trim()) && !result.contains(action.trim())) {
                    result.add(action.trim());
                }
            }
        }
        return result.isEmpty() ? new ArrayList<>(ALL_ACTIONS) : result;
    }

    private Map<String, Object> baseBody(CreditQuota quota, BigDecimal amount,
                                         String refNo, String system, String bizType) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerId", quota.getCustomerId());
        body.put("quotaType", quota.getQuotaType());
        body.put("amount", amount);
        body.put("referenceId", refNo);
        body.put("businessSystem", system);
        body.put("businessType", bizType);
        body.put("createdBy", ReportMetrics.DEMO_CREATED_BY);
        body.put("remarks", "演示数据 · " + ReportMetrics.labelOfBusinessSystem(system));
        return body;
    }

    private List<CreditQuota> pickQuotas(List<Long> quotaIds, int quotaCount) {
        List<CreditQuota> candidates = creditQuotaMapper.selectAll().stream()
                .filter(q -> "ACTIVE".equals(q.getQuotaStatus()))
                .filter(q -> !q.getQuotaType().startsWith(DEMO_GROUP_PREFIX))
                .filter(q -> q.getAvailableQuota() == null || q.getAvailableQuota().signum() > 0)
                .collect(Collectors.toList());
        if (quotaIds != null && !quotaIds.isEmpty()) {
            List<CreditQuota> picked = candidates.stream()
                    .filter(q -> quotaIds.contains(q.getQuotaId()))
                    .collect(Collectors.toList());
            if (!picked.isEmpty()) {
                return picked;
            }
        }
        return candidates.stream().limit(quotaCount).collect(Collectors.toList());
    }

    /** 单笔金额：总额度的 1%~5%，向下取整到万元，最低 5 万元 */
    private BigDecimal randomAmount(CreditQuota quota, Random rnd) {
        BigDecimal total = quota.getTotalQuota() == null ? BigDecimal.ZERO : quota.getTotalQuota();
        int percent = 1 + rnd.nextInt(5);
        BigDecimal raw = total.multiply(BigDecimal.valueOf(percent))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal amount = raw.divide(TEN_THOUSAND, 0, RoundingMode.DOWN).multiply(TEN_THOUSAND);
        return amount.compareTo(MIN_EVENT_AMOUNT) < 0 ? MIN_EVENT_AMOUNT : amount;
    }

    private QuotaResponseDTO postQuotaAction(Long quotaId, String action, Map<String, Object> body, String token) {
        String url = baseUrl() + "/api/v1/quotas/" + quotaId + "/" + action;
        return postJson(url, body, token, QuotaResponseDTO.class);
    }

    private <T> T postJson(String url, Object body, String token, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        try {
            return restTemplate.postForObject(url, new HttpEntity<>(body, headers), type);
        } catch (Exception e) {
            log.warn("演示造数调用 {} 失败：{}", url, e.getMessage());
            return null;
        }
    }

    /** 把演示流水的交易时间挪到历史时间线，让趋势报表有曲线 */
    private void backfillTime(String refNo, String transactionType, LocalDateTime occurredAt) {
        try {
            QuotaUsageDetail detail = quotaUsageDetailMapper.selectByBusinessRefNoAndType(refNo, transactionType);
            if (detail != null) {
                quotaUsageDetailMapper.updateTransactionTime(detail.getDetailId(), occurredAt);
            }
        } catch (Exception e) {
            log.warn("演示数据时间回填失败 refNo={} type={}：{}", refNo, transactionType, e.getMessage());
        }
    }

    /**
     * 基于现有额度要素原地映射为 5 类典型户标签（纯只读分类，不改写数据库余额或 SIM_ 隔离数据）。
     * 优先级：减额超占锁死户 > 多源冻结锁桶户 > 非循环项目贷户 > 低风险缓释抵扣户 > 正常循环户。
     */
    static String[] classifyArchetype(CreditQuota quota, BigDecimal total, BigDecimal used, boolean overLimit) {
        if (quota != null) {
            BigDecimal nominalOver = quota.getNominalOverLimitAmt() == null ? BigDecimal.ZERO : quota.getNominalOverLimitAmt();
            BigDecimal exposureOver = quota.getOverLimitAmt() == null ? BigDecimal.ZERO : quota.getOverLimitAmt();
            if (overLimit || nominalOver.signum() > 0 || exposureOver.signum() > 0
                    || (total.signum() > 0 && used.compareTo(total) >= 0)) {
                return ARCHETYPE_DEFS.get(3);
            }
            BigDecimal frozen = quota.getFrozenQuota() == null ? BigDecimal.ZERO : quota.getFrozenQuota();
            if ("FROZEN".equalsIgnoreCase(quota.getQuotaStatus()) || frozen.signum() > 0) {
                return ARCHETYPE_DEFS.get(4);
            }
            String qType = quota.getQuotaType() == null ? "" : quota.getQuotaType().toUpperCase();
            String subtype = quota.getQuotaSubtype() == null ? "" : quota.getQuotaSubtype();
            if ("NON_REVOLVING".equalsIgnoreCase(quota.getRevolvingType())
                    || qType.contains("FIXED_ASSET") || qType.contains("PROJECT")
                    || subtype.contains("固定资产") || subtype.contains("项目")) {
                return ARCHETYPE_DEFS.get(1);
            }
            BigDecimal mitigantDeducted = quota.getMitigantDeducted() == null ? BigDecimal.ZERO : quota.getMitigantDeducted();
            BigDecimal minMarginRatio = quota.getMinMarginRatio() == null ? BigDecimal.ZERO : quota.getMinMarginRatio();
            String guarantee = quota.getGuaranteeInfo() == null ? "" : quota.getGuaranteeInfo();
            if ("LOW_RISK".equalsIgnoreCase(quota.getRiskCategory())
                    || "POOL_NETTING".equalsIgnoreCase(quota.getMitigantMode())
                    || mitigantDeducted.signum() > 0 || minMarginRatio.signum() > 0
                    || guarantee.contains("保证金") || guarantee.contains("存单")) {
                return ARCHETYPE_DEFS.get(2);
            }
        }
        return ARCHETYPE_DEFS.get(0);
    }

    private List<Map<String, Object>> buildArchetypeSummary(List<Map<String, Object>> quotas) {
        List<Map<String, Object>> summary = new ArrayList<>();
        for (String[] def : ARCHETYPE_DEFS) {
            List<Object> matchedQuotaIds = new ArrayList<>();
            List<Object> matchedCustomerIds = new ArrayList<>();
            for (Map<String, Object> q : quotas) {
                if (def[0].equals(q.get("archetypeCode"))) {
                    matchedQuotaIds.add(q.get("quotaId"));
                    Object cid = q.get("customerId");
                    if (cid != null && !matchedCustomerIds.contains(cid)) {
                        matchedCustomerIds.add(cid);
                    }
                }
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("code", def[0]);
            entry.put("tag", def[1]);
            entry.put("description", def[2]);
            entry.put("scenario", def[3]);
            entry.put("matchedCount", matchedQuotaIds.size());
            entry.put("matchedQuotaIds", matchedQuotaIds);
            entry.put("matchedCustomerIds", matchedCustomerIds);
            summary.add(entry);
        }
        return summary;
    }

    private static String blankToDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }

    private Map<String, String> customerNameMap() {
        Map<String, String> names = new LinkedHashMap<>();
        for (CustomerInfo customer : customerInfoMapper.selectAll()) {
            names.put(customer.getCustomerId(), customer.getCustomerName());
        }
        return names;
    }

    private void addFailure(List<String> messages, String message) {
        if (messages.size() < 5) {
            messages.add(message);
        }
    }

    private static boolean success(QuotaResponseDTO resp) {
        return resp != null && resp.isSuccess();
    }

    private static String message(QuotaResponseDTO resp) {
        return resp == null ? "无响应" : resp.getMessage();
    }

    private String baseUrl() {
        if (selfBaseUrl != null && !selfBaseUrl.isBlank()) {
            return selfBaseUrl.endsWith("/") ? selfBaseUrl.substring(0, selfBaseUrl.length() - 1) : selfBaseUrl;
        }
        return "http://127.0.0.1:" + serverPort;
    }

    private static RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(20000);
        return new RestTemplate(factory);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static long toNumber(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static BigDecimal toDecimal(Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
