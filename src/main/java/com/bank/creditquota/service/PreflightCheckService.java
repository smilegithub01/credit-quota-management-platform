package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.PreflightCandidateDTO;
import com.bank.creditquota.dto.PreflightLayerResultDTO;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.ActionSuggestion;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.HierarchyTraceNode;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.RuleCheckItem;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.dto.RescuePlanOption;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.bank.creditquota.entity.QuotaUsageDetail;
import com.bank.creditquota.enums.DataRealm;
import com.bank.creditquota.enums.ExposureBasisMode;
import com.bank.creditquota.enums.QuotaOpMode;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.PrecheckSnapshotMapper;
import com.bank.creditquota.mapper.QuotaUsageDetailMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 业务前试算与规则预检引擎（Batch 1 · PR-5 升级版）。
 * <p>
 * 核心保证：
 * - 不修改任何真实额度账本（sideEffect=false）
 * - 支持 exposureBasisMode（默认 CONFIRMED_ONLY；WITH_EXPECTED 可产 CONDITIONAL_PASS，TC-03）
 * - 纳入三时间轴校验、锁桶/超占校验、最低保证金比例与敞口校验（TC-01 / TC-02a / TC-02b）
 * - 调用 RescuePlanSolver 产出确定性破局方案
 * - 落库 t_precheck_snapshot 并返回 snapshotNo
 * - Fail-Closed 兜底（TC-18）：查询 DB/Redis 超时或异常时强制返回 decision=BLOCK + UQMS-S003，绝不返回 PASS
 */
@Service
public class PreflightCheckService {

    private static final Logger log = LoggerFactory.getLogger(PreflightCheckService.class);

    public static final String STATUS_PASS = "PASS";
    public static final String STATUS_CONDITIONAL_PASS = "CONDITIONAL_PASS";
    public static final String STATUS_WARN = "WARN";
    public static final String STATUS_BLOCK = "BLOCK";

    private static final DateTimeFormatter SNAPSHOT_TS_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int SNAPSHOT_TTL_HOURS = 24;

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired(required = false)
    private CustomerInfoMapper customerInfoMapper;

    @Autowired(required = false)
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Autowired(required = false)
    private ProductQuotaConfigService productQuotaConfigService;

    @Autowired(required = false)
    private CreditNodeLockMapper creditNodeLockMapper;

    @Autowired(required = false)
    private PrecheckSnapshotMapper precheckSnapshotMapper;

    @Autowired(required = false)
    private RescuePlanSolver rescuePlanSolver;

    @Autowired(required = false)
    private ObjectMapper objectMapper;

    @Autowired(required = false)
    private QuotaResolver quotaResolver;

    @Value("${uqms.sim.enabled:false}")
    private boolean simEnabled = false;

    public PreflightCheckResponseDTO check(PreflightCheckRequestDTO request) {
        PreflightCheckResponseDTO resp = new PreflightCheckResponseDTO();
        resp.setCheckedAt(LocalDateTime.now());
        resp.setSideEffect(false);

        if (request == null) {
            addRule(resp, "REQUEST_INVALID", "请求参数校验", "null", "非空请求体", "阻断",
                    STATUS_BLOCK, UqmsErrorCode.B001.getCode(), "预检请求参数不能为空");
            finalizeVerdict(resp);
            return resp;
        }

        try {
            return doCheck(request, resp);
        } catch (Exception ex) {
            // Fail-Closed (TC-18)：任何 DB/Redis 超时或运行时异常，强制 BLOCK + UQMS-S003，绝不返回 PASS
            log.error("Preflight check failed closed due to system error: customerId={}, quotaId={}",
                    request.getCustomerId(), request.getQuotaId(), ex);
            return buildFailClosedResponse(request, ex);
        }
    }

    private PreflightCheckResponseDTO doCheck(PreflightCheckRequestDTO request, PreflightCheckResponseDTO resp) {
        String action = normalizeAction(request.getActionType());
        boolean isPreOccupy = "PRE_OCCUPY".equals(action) || Boolean.TRUE.equals(request.getPreOccupy());
        ExposureBasisMode basisMode = normalizeBasisMode(request.getExposureBasisMode());
        BigDecimal amount = safe(request.getAmount());
        String origCurrency = (request.getOrigCurrency() != null && !request.getOrigCurrency().isBlank())
                ? request.getOrigCurrency().trim().toUpperCase() : "CNY";
        BigDecimal fxRate = (request.getFxRate() != null && request.getFxRate().compareTo(BigDecimal.ZERO) > 0)
                ? request.getFxRate() : BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
        BigDecimal marginAmount = safe(request.getMarginAmount());
        BigDecimal expectedRelease = safe(request.getExpectedReleaseAmount());

        resp.setActionType(action);
        resp.setExposureBasisMode(basisMode.name());
        resp.setOrigCurrency(origCurrency);
        resp.setFxRate(fxRate);
        resp.setRequestAmount(amount);
        resp.setMarginAmount(marginAmount);
        resp.setCustomerId(request.getCustomerId());
        String normalizedProduct = normalizeProductType(request.getProductType());
        resp.setProductType(normalizedProduct);

        // 1. 定位目标额度（只读查询，统一走 QuotaResolver）
        CreditQuota target;
        try {
            target = resolveTargetQuota(request, action);
        } catch (BusinessException be) {
            String errCode = extractUqmsCode(be.getMessage(), UqmsErrorCode.B002.getCode());
            boolean candidateEligibleCode = UqmsErrorCode.B001.getCode().equals(errCode)
                    || UqmsErrorCode.B003.getCode().equals(errCode);
            boolean hasCustomerWithoutQuotaId = request.getQuotaId() == null
                    && request.getCustomerId() != null && !request.getCustomerId().isBlank();
            if (candidateEligibleCode && hasCustomerWithoutQuotaId) {
                List<CreditQuota> customerRows = creditQuotaMapper.selectByCustomerId(request.getCustomerId().trim());
                List<PreflightCandidateDTO> candidates = PreflightLayerEvaluator.buildCandidates(
                        customerRows, normalizedProduct, LocalDate.now());
                if (!candidates.isEmpty()) {
                    resp.setCandidates(candidates);
                    resp.setVerdict("WARN");
                    resp.setDecision("WARN");
                    resp.setSummary("未指定额度ID，已返回 " + candidates.size() + " 条候选额度供选择");
                    addRule(resp, "QUOTA_CANDIDATES", "候选额度选择", "找到 " + candidates.size() + " 条候选",
                            "额度台账 (t_credit_quota)", "待选择", STATUS_WARN, null,
                            "未传额度ID，请从 candidates 列表中选择目标额度后重新试算");
                    finalizeVerdict(resp);
                    return resp;
                }
            }
            if (UqmsErrorCode.B002.getCode().equals(errCode) && hasCustomerWithoutQuotaId && creditQuotaMapper != null) {
                List<CreditQuota> customerRows = creditQuotaMapper.selectByCustomerId(request.getCustomerId().trim());
                List<PreflightCandidateDTO> candidates = PreflightLayerEvaluator.buildCandidates(
                        customerRows, null, LocalDate.now());
                if (!candidates.isEmpty()) {
                    resp.setCandidates(candidates);
                }
            }
            addRule(resp, "QUOTA_EXIST", "目标额度定位", "未命中或数据校验失败", "额度台账 (t_credit_quota)",
                    "阻断", STATUS_BLOCK, errCode, be.getMessage());
            addSuggestion(resp, "STATUS", "核对客户、产品、数据域或指定 quotaId",
                    UqmsErrorCode.B003.getCode().equals(errCode)
                            ? "存在多条同级候选或数据域异常，请明确指定 quotaId 或核查祖先链。"
                            : "请检查客户编号、额度ID、数据域与产品类型是否匹配，或在“额度管理”中先行创建对应授信额度。",
                    null, null, null, null);
            finalizeVerdict(resp);
            persistSnapshotSafely(request, resp);
            return resp;
        }
        if (target == null) {
            if (request.getQuotaId() == null && request.getCustomerId() != null
                    && !request.getCustomerId().isBlank() && creditQuotaMapper != null) {
                List<CreditQuota> customerRows = creditQuotaMapper.selectByCustomerId(request.getCustomerId().trim());
                List<PreflightCandidateDTO> candidates = PreflightLayerEvaluator.buildCandidates(
                        customerRows, null, LocalDate.now());
                if (!candidates.isEmpty()) {
                    resp.setCandidates(candidates);
                }
            }
            addRule(resp, "QUOTA_EXIST", "目标额度定位", "未找到匹配记录", "额度台账 (t_credit_quota)",
                    "无法试算", STATUS_BLOCK, UqmsErrorCode.B002.getCode(),
                    "未找到该客户/产品对应的授信额度记录");
            addSuggestion(resp, "STATUS", "先建立或核对授信额度",
                    "请检查客户编号、额度ID与产品类型是否匹配，或在“额度管理”中先行创建对应授信额度。",
                    null, null, null, null);
            finalizeVerdict(resp);
            persistSnapshotSafely(request, resp);
            return resp;
        }

        // P1-5: 传了 quotaId 且同时传了 customerId，但额度不属该客户时明确阻断
        if (request.getQuotaId() != null
                && request.getCustomerId() != null && !request.getCustomerId().isBlank()
                && target.getCustomerId() != null
                && !request.getCustomerId().trim().equalsIgnoreCase(target.getCustomerId().trim())) {
            resp.setQuotaId(target.getQuotaId());
            resp.setCustomerId(request.getCustomerId().trim());
            addRule(resp, "QUOTA_OWNERSHIP", "额度归属校验",
                    "额度归属客户 " + target.getCustomerId(),
                    "请求客户 " + request.getCustomerId().trim(),
                    "阻断", STATUS_BLOCK, UqmsErrorCode.B003.getCode(),
                    "指定额度 quotaId=" + target.getQuotaId() + " 不属于客户 " + request.getCustomerId().trim());
            finalizeVerdict(resp);
            persistSnapshotSafely(request, resp);
            return resp;
        }
        resp.setQuotaId(target.getQuotaId());
        resp.setCustomerId(target.getCustomerId());
        resp.setRevolvingType((target.getRevolvingType() != null && !target.getRevolvingType().isBlank())
                ? target.getRevolvingType().trim().toUpperCase() : null);
        resp.setCustomerName(resolveCustomerName(target.getCustomerId()));
        resp.setProductType(target.getQuotaType());
        boolean preAllocated = isPreAllocatedQuota(target);
        resp.setAllocationMode(preAllocated ? "PRE_ALLOCATED" : "SHARED");

        ProductQuotaConfigDTO productCfg = resolveProductConfig(target.getQuotaType());
        resp.setProductName(productCfg != null ? productCfg.getProductName() : target.getQuotaType());

        // C. 预检单口径：顶层、层级校验、追踪链、候选列表严格共用 QuotaBalanceCalculator 单源结果
        QuotaBalanceCalculator.QuotaBalance targetBalance = QuotaBalanceCalculator.calculate(target, LocalDate.now());
        BigDecimal total = targetBalance.limit();
        BigDecimal used = targetBalance.exposureOccupied();
        BigDecimal frozen = targetBalance.frozenOccupied();
        BigDecimal available = targetBalance.available();

        // 折算名义金额与敞口金额（名义 - 低风险缓释保证金）
        BigDecimal ccf = resolveEffectiveCcf(request, target);
        BigDecimal cnyNominal = amount.multiply(fxRate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal cnyExposure = cnyNominal.subtract(marginAmount).max(BigDecimal.ZERO)
                .multiply(ccf).setScale(2, RoundingMode.HALF_UP);
        resp.setCnyNominalAmount(cnyNominal);
        resp.setCcfRate(ccf);
        resp.setCnyExposureAmount(cnyExposure);

        BigDecimal confirmedAvailExposure = targetBalance.available();
        BigDecimal effectiveAvailExposure = (basisMode == ExposureBasisMode.WITH_EXPECTED)
                ? confirmedAvailExposure.add(expectedRelease)
                : confirmedAvailExposure;
        resp.setAvailableExposure(confirmedAvailExposure);
        resp.setEffectiveAvailableExposure(effectiveAvailExposure);

        // 2. 额度状态校验
        boolean statusOk = "ACTIVE".equals(target.getQuotaStatus());
        addRule(resp, "QUOTA_STATUS", "额度激活状态",
                target.getQuotaStatus(),
                "须为 ACTIVE（额度台账）",
                statusOk ? "保持 ACTIVE" : "阻断：状态不可用",
                statusOk ? STATUS_PASS : STATUS_BLOCK,
                statusOk ? null : UqmsErrorCode.B007.getCode(),
                statusOk ? "目标额度处于正常启用状态" : "当前额度状态为 " + target.getQuotaStatus() + "，不可执行当前动作");
        if (!statusOk) {
            addSuggestion(resp, "STATUS", "核查并恢复额度状态",
                    "当前额度处于 " + target.getQuotaStatus() + " 状态，请确认解冻/启用审批后再发起业务。",
                    null, null, null, null);
        }

        // 2b. 锁桶校验与超占校验
        checkLockBucketsAndOverOccupancy(target, resp);

        // 3. 三时间轴校验（额度有效期 + 单笔业务最晚到期日 + 最长周期天数 + 清理截止日）
        checkThreeTimelines(target, request, resp);

        // 4. 产品配置规则校验
        BigDecimal maxSingleCap = null;
        if (productCfg != null) {
            boolean prodActive = !"INACTIVE".equalsIgnoreCase(productCfg.getStatus());
            addRule(resp, "PRODUCT_STATUS", "产品配置状态",
                    productCfg.getProductName() + " (" + productCfg.getStatus() + ")",
                    "须为 ACTIVE（产品额度配置中心）",
                    prodActive ? "允许办理" : "阻断：产品已停用",
                    prodActive ? STATUS_PASS : STATUS_BLOCK,
                    prodActive ? null : UqmsErrorCode.B013.getCode(),
                    prodActive ? "产品规则配置已启用" : "产品配置已停用，禁止新增占用或预占");
            if (!prodActive && isOccupyLike(action)) {
                addSuggestion(resp, "CONFIG", "启用产品配置或切换产品",
                        "产品 [" + productCfg.getProductName() + "] 当前已停用，请在“产品额度配置”中启用或更换其他授信产品。",
                        null, null, null, null);
            }

            if (isPreOccupy) {
                boolean allowPre = !Boolean.FALSE.equals(productCfg.getAllowPreOccupy());
                addRule(resp, "PRODUCT_PRE_OCCUPY", "产品预占开关",
                        allowPre ? "允许预占" : "禁止预占",
                        "allowPreOccupy=true（产品额度配置）",
                        allowPre ? "允许发起预占" : "阻断：禁止预占",
                        allowPre ? STATUS_PASS : STATUS_BLOCK,
                        allowPre ? null : UqmsErrorCode.B023.getCode(),
                        allowPre ? "当前产品支持额度预占" : "该产品配置为不允许预占，请改用正式占用或调整产品配置");
                if (!allowPre) {
                    addSuggestion(resp, "CONFIG", "切换为正式占用或放开预占开关",
                            "产品 [" + productCfg.getProductName() + "] 不允许预占，请改选 OCCUPY 正式占用或联系管理员调整产品规则。",
                            null, null, null, null);
                }
            }

            if (isOccupyLike(action) && productCfg.getMaxSingleRatio() != null && total.compareTo(BigDecimal.ZERO) > 0) {
                maxSingleCap = total.multiply(productCfg.getMaxSingleRatio()).setScale(2, RoundingMode.DOWN);
                String pct = productCfg.getMaxSingleRatio().multiply(HUNDRED)
                        .stripTrailingZeros().toPlainString();
                boolean ratioOk = cnyNominal.compareTo(maxSingleCap) <= 0;
                BigDecimal actualRatioPct = cnyNominal.multiply(HUNDRED)
                        .divide(total, 2, RoundingMode.HALF_UP);
                addRule(resp, "PRODUCT_SINGLE_RATIO", "单笔占用比例上限",
                        "¥" + fmt(cnyNominal) + "（占比 " + actualRatioPct + "%）",
                        "≤ " + pct + "%（¥" + fmt(maxSingleCap) + "，产品配置）",
                        ratioOk ? "合规（余 ¥" + fmt(maxSingleCap.subtract(cnyNominal)) + "）"
                                : "超出 ¥" + fmt(cnyNominal.subtract(maxSingleCap)),
                        ratioOk ? STATUS_PASS : STATUS_BLOCK,
                        ratioOk ? null : UqmsErrorCode.B023.getCode(),
                        ratioOk ? "单笔金额在产品上限比例内"
                                : "单笔超过产品 [" + productCfg.getProductName() + "] 上限比例 " + pct + "%");
            }

            // 担保要求（软提示 WARN）
            if (isOccupyLike(action) && Boolean.TRUE.equals(productCfg.getGuaranteeRequired())) {
                String gMode = request.getGuaranteeMode() != null ? request.getGuaranteeMode().trim().toUpperCase() : "";
                boolean creditOnly = gMode.isEmpty() || "CREDIT".equals(gMode);
                addRule(resp, "PRODUCT_GUARANTEE", "担保方式要求",
                        gMode.isEmpty() ? "未指定" : gMode,
                        "需落实抵质押/保证（产品配置）",
                        creditOnly ? "需补充担保信息" : "已满足担保方式",
                        creditOnly ? STATUS_WARN : STATUS_PASS,
                        null,
                        creditOnly ? "该产品默认要求落实担保措施，当前为信用/未指定，建议核实押品或审批特批"
                                : "已指定担保方式：" + gMode);
                if (creditOnly) {
                    addSuggestion(resp, "GUARANTEE", "补充担保或抵质押物",
                            "产品 [" + productCfg.getProductName() + "] 要求担保措施，请在发起前关联有效押品或改为保证/抵质押方式。",
                            null, null, null, null);
                }
            }

            // 期限要求（软提示 WARN）
            if (isOccupyLike(action) && request.getTermMonths() != null && productCfg.getDefaultTermMonths() != null) {
                boolean termOk = request.getTermMonths() <= productCfg.getDefaultTermMonths();
                addRule(resp, "PRODUCT_TERM", "业务期限检查",
                        request.getTermMonths() + " 个月",
                        "建议 ≤ " + productCfg.getDefaultTermMonths() + " 个月（产品配置）",
                        termOk ? "标准期限内" : "超出标准期限 " + (request.getTermMonths() - productCfg.getDefaultTermMonths()) + " 个月",
                        termOk ? STATUS_PASS : STATUS_WARN,
                        null,
                        termOk ? "业务期限符合产品标准" : "业务期限超过产品默认期限，可能需要升级审批");
                if (!termOk) {
                    addSuggestion(resp, "TERM", "缩短期限或走超期限审批",
                            "建议将业务期限调整至 " + productCfg.getDefaultTermMonths() + " 个月以内，或在审批单中补充超期限说明。",
                            null, null, null, null);
                }
            }
        }

        // 4b. 最低保证金比例校验（TC-02b）
        if (isOccupyLike(action)
                && target.getMinMarginRatio() != null
                && target.getMinMarginRatio().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal requiredMargin = cnyNominal.multiply(target.getMinMarginRatio()).setScale(2, RoundingMode.CEILING);
            boolean marginOk = marginAmount.compareTo(requiredMargin) >= 0;
            String pct = target.getMinMarginRatio().multiply(HUNDRED).stripTrailingZeros().toPlainString();
            addRule(resp, "MIN_MARGIN_RATIO", "最低保证金比例",
                    "已缴 ¥" + fmt(marginAmount),
                    "≥ " + pct + "%（需 ¥" + fmt(requiredMargin) + "）",
                    marginOk ? "达标（余 ¥" + fmt(marginAmount.subtract(requiredMargin)) + "）"
                            : "不足，缺口 ¥" + fmt(requiredMargin.subtract(marginAmount)),
                    marginOk ? STATUS_PASS : STATUS_BLOCK,
                    marginOk ? null : UqmsErrorCode.B023.getCode(),
                    marginOk ? "保证金金额满足最低比例要求"
                            : "最低保证金比例不足，需补足 ¥" + fmt(requiredMargin.subtract(marginAmount)));
        }

        // 5. 核心余额/敞口动作校验（TC-01 / TC-02a / TC-03）
        BigDecimal projectedTargetAvail = available;
        BigDecimal minAncestorSharedAvail = null;
        if (isOccupyLike(action)) {
            boolean confirmedOk = confirmedAvailExposure.compareTo(cnyExposure) >= 0;
            boolean expectedOk = (basisMode == ExposureBasisMode.WITH_EXPECTED)
                    && effectiveAvailExposure.compareTo(cnyExposure) >= 0;
            projectedTargetAvail = confirmedAvailExposure.subtract(cnyExposure);

            if (confirmedOk) {
                addRule(resp, "SELF_BALANCE", "自身可用额度/敞口",
                        "可用敞口 ¥" + fmt(confirmedAvailExposure) + "（名义总额 ¥" + fmt(total) + "）",
                        "≥ 拟占敞口 ¥" + fmt(cnyExposure) + "（口径=" + basisMode.name() + "）",
                        "剩余 ¥" + fmt(projectedTargetAvail),
                        STATUS_PASS, null, "自身可用额度/敞口充足");
            } else if (expectedOk) {
                BigDecimal projWithExpected = effectiveAvailExposure.subtract(cnyExposure);
                addRule(resp, "SELF_BALANCE", "自身可用额度/敞口（含预计释放）",
                        "实占可用 ¥" + fmt(confirmedAvailExposure) + " + 预计释放 ¥" + fmt(expectedRelease)
                                + " = ¥" + fmt(effectiveAvailExposure),
                        "≥ 拟占敞口 ¥" + fmt(cnyExposure) + "（口径=WITH_EXPECTED）",
                        "预计剩余 ¥" + fmt(projWithExpected),
                        STATUS_CONDITIONAL_PASS, null,
                        "仅实占口径缺口 ¥" + fmt(cnyExposure.subtract(confirmedAvailExposure))
                                + "，计入预计释放 ¥" + fmt(expectedRelease) + " 后有条件通过（CONDITIONAL_PASS）");
            } else {
                addRule(resp, "SELF_BALANCE", "自身可用额度/敞口",
                        "可用敞口 ¥" + fmt(confirmedAvailExposure) + "（名义总额 ¥" + fmt(total) + "）",
                        "≥ 拟占敞口 ¥" + fmt(cnyExposure) + "（口径=" + basisMode.name() + "）",
                        "剩余 ¥" + fmt(projectedTargetAvail),
                        STATUS_BLOCK, UqmsErrorCode.B001.getCode(),
                        "可用敞口不足，缺口 ¥" + fmt(cnyExposure.subtract(confirmedAvailExposure)));
            }
        } else if ("FREEZE".equals(action)) {
            boolean balOk = available.compareTo(amount) >= 0;
            projectedTargetAvail = available.subtract(amount);
            addRule(resp, "SELF_BALANCE", "可冻结余额检查",
                    "¥" + fmt(available) + "（总额 ¥" + fmt(total) + "）",
                    "≥ ¥" + fmt(amount) + "（额度台账）",
                    "剩余 ¥" + fmt(projectedTargetAvail),
                    balOk ? STATUS_PASS : STATUS_BLOCK,
                    balOk ? null : UqmsErrorCode.B001.getCode(),
                    balOk ? "可冻结余额充足" : "可用额度不足，缺口 ¥" + fmt(amount.subtract(available)));
        } else if ("RELEASE".equals(action)) {
            boolean relOk = used.compareTo(amount) >= 0;
            projectedTargetAvail = available.add(amount);
            addRule(resp, "SELF_USED", "可释放已用额度",
                    "已用 ¥" + fmt(used),
                    "≥ ¥" + fmt(amount) + "（释放上限）",
                    "释放后可用 ¥" + fmt(projectedTargetAvail),
                    relOk ? STATUS_PASS : STATUS_BLOCK,
                    relOk ? null : UqmsErrorCode.B009.getCode(),
                    relOk ? "已用额度充足，可正常释放" : "释放金额大于当前已用额度，超出 ¥" + fmt(amount.subtract(used)));
        } else if ("ADJUST".equals(action)) {
            BigDecimal minRequired = used.add(frozen);
            boolean adjOk = amount.compareTo(minRequired) >= 0;
            projectedTargetAvail = amount.subtract(minRequired);
            addRule(resp, "ADJUST_FLOOR", "调整后额度下限",
                    "已用+冻结 ¥" + fmt(minRequired),
                    "目标总额 ≥ ¥" + fmt(minRequired),
                    "调整后可用 ¥" + fmt(projectedTargetAvail),
                    adjOk ? STATUS_PASS : STATUS_BLOCK,
                    adjOk ? null : UqmsErrorCode.B021.getCode(),
                    adjOk ? "目标总额度可覆盖已用与冻结余额" : "调整后总额度低于已用与冻结之和");
        }

        // 6. 多层管控祖先链追踪与共享上限校验
        List<CreditQuota> ancestors = collectAncestors(target);
        Long blockingAncestorId = null;
        BigDecimal ancestorDeficit = BigDecimal.ZERO;

        List<HierarchyTraceNode> trace = new ArrayList<>();
        boolean[] ancestorCascades = new boolean[ancestors.size()];
        boolean curCascade = !preAllocated;
        for (int i = 0; i < ancestors.size(); i++) {
            ancestorCascades[i] = curCascade;
            if (isPreAllocatedQuota(ancestors.get(i))) {
                curCascade = false;
            }
        }

        for (int idx = ancestors.size() - 1; idx >= 0; idx--) {
            CreditQuota anc = ancestors.get(idx);
            boolean checkAncCap = ancestorCascades[idx] && isOccupyLike(action);
            QuotaBalanceCalculator.QuotaBalance ancBal = QuotaBalanceCalculator.calculate(anc, LocalDate.now());
            BigDecimal ancAvail = ancBal.available();
            BigDecimal ancProj = checkAncCap ? ancAvail.subtract(cnyExposure) : ancAvail;
            String ancStatus = STATUS_PASS;
            String ancNote = checkAncCap ? "共享上限校验通过" : "预分配模式（不重复扣减上级余额）";

            if (!"ACTIVE".equals(anc.getQuotaStatus())) {
                ancStatus = STATUS_BLOCK;
                ancNote = "上级额度状态为 " + anc.getQuotaStatus() + "，阻断下级操作";
                addRule(resp, "ANCESTOR_STATUS_" + anc.getQuotaId(),
                        "上级额度 #" + anc.getQuotaId() + " 状态",
                        anc.getQuotaStatus(),
                        "须为 ACTIVE（多层管控链）",
                        "阻断下级业务", STATUS_BLOCK, UqmsErrorCode.B007.getCode(), ancNote);
            } else {
                String ancValErr = checkValidity(anc);
                if (ancValErr != null) {
                    ancStatus = STATUS_BLOCK;
                    ancNote = "上级额度" + ancValErr;
                    addRule(resp, "ANCESTOR_VALIDITY_" + anc.getQuotaId(),
                            "上级额度 #" + anc.getQuotaId() + " 有效期",
                            formatDateRange(anc),
                            "需在有效期内（多层管控链）",
                            ancNote, STATUS_BLOCK, UqmsErrorCode.B006.getCode(), ancNote);
                } else if (checkAncCap) {
                    if (minAncestorSharedAvail == null || ancAvail.compareTo(minAncestorSharedAvail) < 0) {
                        minAncestorSharedAvail = ancAvail;
                    }
                    boolean ancOk = ancAvail.compareTo(cnyExposure) >= 0;
                    if (!ancOk) {
                        ancStatus = STATUS_BLOCK;
                        BigDecimal deficit = cnyExposure.subtract(ancAvail);
                        ancNote = "共享上限不足，缺口 ¥" + fmt(deficit);
                        if (blockingAncestorId == null || deficit.compareTo(ancestorDeficit) > 0) {
                            blockingAncestorId = anc.getQuotaId();
                            ancestorDeficit = deficit;
                        }
                    }
                    addRule(resp, "ANCESTOR_CAP_" + anc.getQuotaId(),
                            "上级(" + levelLabel(anc.getQuotaLevel()) + ") #" + anc.getQuotaId() + " 共享上限",
                            "可用 ¥" + fmt(ancAvail),
                            "≥ ¥" + fmt(cnyExposure) + "（共享上限联动）",
                            "扣减后 ¥" + fmt(ancProj),
                            ancOk ? STATUS_PASS : STATUS_BLOCK,
                            ancOk ? null : UqmsErrorCode.B005.getCode(),
                            ancOk ? "上级共享上限余额充足" : ancNote);
                }
            }

            HierarchyTraceNode node = new HierarchyTraceNode();
            node.setQuotaId(anc.getQuotaId());
            node.setCustomerId(anc.getCustomerId());
            node.setCustomerName(resolveCustomerName(anc.getCustomerId()));
            node.setQuotaLevel(anc.getQuotaLevel());
            node.setQuotaType(anc.getQuotaType());
            node.setQuotaStatus(anc.getQuotaStatus());
            node.setAllocationMode(isPreAllocatedQuota(anc) ? "PRE_ALLOCATED" : "SHARED");
            node.setTotalQuota(ancBal.limit());
            node.setUsedQuota(ancBal.exposureOccupied());
            node.setAvailableQuota(ancAvail);
            node.setProjectedAvailableQuota(ancProj);
            node.setTargetNode(false);
            node.setStatus(ancStatus);
            node.setNote(ancNote);
            trace.add(node);
        }

        // 目标节点放入链路末尾
        HierarchyTraceNode targetNode = new HierarchyTraceNode();
        targetNode.setQuotaId(target.getQuotaId());
        targetNode.setCustomerId(target.getCustomerId());
        targetNode.setCustomerName(resp.getCustomerName());
        targetNode.setQuotaLevel(target.getQuotaLevel());
        targetNode.setQuotaType(target.getQuotaType());
        targetNode.setQuotaStatus(target.getQuotaStatus());
        targetNode.setAllocationMode(resp.getAllocationMode());
        targetNode.setTotalQuota(total);
        targetNode.setUsedQuota(used);
        targetNode.setAvailableQuota(available);
        targetNode.setProjectedAvailableQuota(projectedTargetAvail);
        targetNode.setTargetNode(true);
        boolean targetBlocked = resp.getRules().stream()
                .anyMatch(r -> STATUS_BLOCK.equals(r.getStatus())
                        && !r.getRuleCode().startsWith("ANCESTOR_"));
        boolean targetConditional = resp.getRules().stream()
                .anyMatch(r -> STATUS_CONDITIONAL_PASS.equals(r.getStatus()));
        boolean targetWarned = resp.getRules().stream()
                .anyMatch(r -> STATUS_WARN.equals(r.getStatus()));
        targetNode.setStatus(targetBlocked ? STATUS_BLOCK
                : (targetConditional ? STATUS_CONDITIONAL_PASS
                : (targetWarned ? STATUS_WARN : STATUS_PASS)));
        targetNode.setNote(targetBlocked ? "本级存在阻断规则"
                : (targetConditional ? "本级计入预计释放后有条件通过"
                : (targetWarned ? "本级有关注提示" : "本级试算通过")));
        trace.add(targetNode);
        resp.setHierarchyTrace(trace);

        // 7. 计算最大可通过金额、可执行建议与确定性破局方案
        if (isOccupyLike(action)) {
            BigDecimal maxPass = available.max(BigDecimal.ZERO);
            if (maxSingleCap != null && maxSingleCap.compareTo(maxPass) < 0) {
                maxPass = maxSingleCap.max(BigDecimal.ZERO);
            }
            if (minAncestorSharedAvail != null && minAncestorSharedAvail.compareTo(maxPass) < 0) {
                maxPass = minAncestorSharedAvail.max(BigDecimal.ZERO);
            }
            resp.setMaxPassingAmount(maxPass);

            if (amount.compareTo(maxPass) > 0 && maxPass.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "FILL_AMOUNT",
                        "调减至最大可通过金额 ¥" + fmt(maxPass),
                        "综合自身可用余额、产品单笔比例上限与上级共享上限，本笔最高可通过 ¥" + fmt(maxPass)
                                + "。可一键回填并重新试算确认。",
                        maxPass, null, null, "一键回填 ¥" + fmt(maxPass));
            }

            BigDecimal needed = amount.subtract(available);
            if (needed.compareTo(BigDecimal.ZERO) > 0 && target.getParentQuotaId() != null) {
                findSiblingDonor(target, needed).ifPresent(donor -> addSuggestion(resp, "GROUP_TRANSFER",
                        "可从同级额度 #" + donor.getQuotaId() + " 调剂 ¥" + fmt(needed),
                        "当前缺口 ¥" + fmt(needed) + "，同父节点下客户 " + donor.getCustomerId()
                                + " 额度 #" + donor.getQuotaId() + " 可用 ¥" + fmt(safe(donor.getAvailableQuota()))
                                + "，可考虑通过集团内额度调剂解决。",
                        null, donor.getQuotaId(), donor.getCustomerId(), null));
            } else if (blockingAncestorId != null && ancestorDeficit.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "GROUP_TRANSFER",
                        "申请上调上级额度 #" + blockingAncestorId + " 至少 ¥" + fmt(ancestorDeficit),
                        "本级余额满足但受上级共享上限阻断，缺口 ¥" + fmt(ancestorDeficit)
                                + "，建议发起上级额度调增或减少同组其他成员占用。",
                        null, blockingAncestorId, null, null);
            }

            // 调用确定性破局求解器（仅在存在敞口或保证金阻断时产出方案）
            RescuePlanSolver solver = rescuePlanSolver != null ? rescuePlanSolver : new RescuePlanSolver();
            List<RescuePlanOption> plans = solver.solve(new RescuePlanSolver.SolverInput(
                    cnyNominal,
                    marginAmount,
                    ccf,
                    confirmedAvailExposure,
                    target.getMinMarginRatio(),
                    maxSingleCap,
                    minAncestorSharedAvail
            ));
            resp.setRescuePlans(plans);
        } else if ("RELEASE".equals(action)) {
            resp.setMaxPassingAmount(used.max(BigDecimal.ZERO));
            if (amount.compareTo(used) > 0 && used.compareTo(BigDecimal.ZERO) > 0) {
                addSuggestion(resp, "FILL_AMOUNT",
                        "调减至当前最大可释放金额 ¥" + fmt(used),
                        "当前已用余额为 ¥" + fmt(used) + "，可一键回填后重新试算。",
                        used, null, null, "一键回填 ¥" + fmt(used));
            }
        }

        // P1-5: 逐层校验结果（品种分项 -> 批复 -> 单一 -> 集团）
        populateLayerEvaluation(target, resp);
        finalizeVerdict(resp);
        persistSnapshotSafely(request, resp);
        return resp;
    }

    private void checkLockBucketsAndOverOccupancy(CreditQuota target, PreflightCheckResponseDTO resp) {
        if (creditNodeLockMapper != null && target.getQuotaId() != null) {
            List<CreditNodeLock> activeLocks = creditNodeLockMapper.selectActiveByQuotaId(target.getQuotaId());
            if (activeLocks != null && !activeLocks.isEmpty()) {
                String sources = activeLocks.stream()
                        .map(CreditNodeLock::getLockSource)
                        .distinct()
                        .collect(Collectors.joining(", "));
                addRule(resp, "NODE_LOCK_BUCKET", "额度节点锁桶校验",
                        "存在 " + activeLocks.size() + " 条活跃锁 (" + sources + ")",
                        "须无活跃锁（t_credit_node_lock）",
                        "阻断：节点已被锁定",
                        STATUS_BLOCK, UqmsErrorCode.B007.getCode(),
                        "额度节点存在活跃锁源 [" + sources + "]，需按锁源逐一解锁后才可办理");
            }
        }
        boolean overOcc = LedgerSupport.isOverOccupied(target)
                || safe(target.getOverLimitAmt()).compareTo(BigDecimal.ZERO) > 0;
        if (overOcc) {
            addRule(resp, "OVER_OCCUPIED_CHECK", "超占/超限状态校验",
                    "名义超限 ¥" + fmt(safe(target.getNominalOverLimitAmt()))
                            + " / 敞口超限 ¥" + fmt(safe(target.getOverLimitAmt())),
                    "超限金额须为 0.00",
                    "阻断：节点处于超占状态",
                    STATUS_BLOCK, UqmsErrorCode.B007.getCode(),
                    "额度节点当前存在超占或敞口超限，禁止新增占用");
        }
    }

    private void checkThreeTimelines(CreditQuota target, PreflightCheckRequestDTO request, PreflightCheckResponseDTO resp) {
        // 时间轴 1：额度自身有效期
        String validityErr = checkValidity(target);
        addRule(resp, "QUOTA_VALIDITY", "额度有效期",
                formatDateRange(target),
                "当前时间需在生效~到期日内",
                validityErr == null ? "有效期内" : validityErr,
                validityErr == null ? STATUS_PASS : STATUS_BLOCK,
                validityErr == null ? null : UqmsErrorCode.B006.getCode(),
                validityErr == null ? "额度在有效期内" : validityErr);

        LocalDate bizMaturity = request.getBusinessMaturityDate();
        if (bizMaturity == null) {
            return;
        }

        // 时间轴 2：单笔业务最晚到期日
        if (target.getSingleBizMaxMaturity() != null) {
            boolean ok = !bizMaturity.isAfter(target.getSingleBizMaxMaturity());
            addRule(resp, "TIMELINE_MAX_MATURITY", "单笔业务最晚到期日",
                    bizMaturity.toString(),
                    "≤ " + target.getSingleBizMaxMaturity() + "（额度三时间轴）",
                    ok ? "符合最晚到期日" : "超出最晚到期日",
                    ok ? STATUS_PASS : STATUS_BLOCK,
                    ok ? null : UqmsErrorCode.B006.getCode(),
                    ok ? "业务到期日在单笔最晚到期日内"
                            : "业务到期日 " + bizMaturity + " 超过单笔最晚到期日 " + target.getSingleBizMaxMaturity());
        }

        // 时间轴 3：单笔业务最长周期（天）
        if (target.getMaxTenorDays() != null && target.getMaxTenorDays() > 0) {
            LocalDate valueDate = request.getValueDate() != null ? request.getValueDate() : LocalDate.now();
            long tenorDays = ChronoUnit.DAYS.between(valueDate, bizMaturity);
            boolean ok = tenorDays <= target.getMaxTenorDays();
            addRule(resp, "TIMELINE_MAX_TENOR", "单笔业务最长周期",
                    tenorDays + " 天",
                    "≤ " + target.getMaxTenorDays() + " 天（额度三时间轴）",
                    ok ? "符合周期上限" : "超期 " + (tenorDays - target.getMaxTenorDays()) + " 天",
                    ok ? STATUS_PASS : STATUS_BLOCK,
                    ok ? null : UqmsErrorCode.B006.getCode(),
                    ok ? "业务周期在允许范围内" : "业务周期超过单笔最长周期 " + target.getMaxTenorDays() + " 天");
        }

        // 附加时间轴：额度清理截止日
        if (target.getQuotaCleanUpDate() != null) {
            boolean ok = !bizMaturity.isAfter(target.getQuotaCleanUpDate());
            addRule(resp, "TIMELINE_CLEAN_UP_DATE", "额度清理截止日",
                    bizMaturity.toString(),
                    "≤ " + target.getQuotaCleanUpDate() + "（额度三时间轴）",
                    ok ? "符合清理截止日" : "超过清理截止日",
                    ok ? STATUS_PASS : STATUS_BLOCK,
                    ok ? null : UqmsErrorCode.B006.getCode(),
                    ok ? "业务到期日在额度清理截止日内"
                            : "业务到期日 " + bizMaturity + " 超过额度清理截止日 " + target.getQuotaCleanUpDate());
        }
    }

    private PreflightCheckResponseDTO buildFailClosedResponse(PreflightCheckRequestDTO request, Exception ex) {
        PreflightCheckResponseDTO resp = new PreflightCheckResponseDTO();
        resp.setCheckedAt(LocalDateTime.now());
        resp.setSideEffect(false);
        resp.setCustomerId(request.getCustomerId());
        resp.setQuotaId(request.getQuotaId());
        resp.setProductType(request.getProductType());
        resp.setActionType(normalizeAction(request.getActionType()));
        resp.setExposureBasisMode(normalizeBasisMode(request.getExposureBasisMode()).name());
        resp.setRequestAmount(safe(request.getAmount()));

        String errMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        addRule(resp, "SYSTEM_FAIL_CLOSED", "系统依赖可用性（Fail-Closed）",
                "异常: " + errMsg,
                "DB/Redis 必须健康可用",
                "强制阻断（绝不放行）",
                STATUS_BLOCK, UqmsErrorCode.S003.getCode(),
                "预检依赖查询超时或异常，触发 Fail-Closed 保护：" + UqmsErrorCode.S003.getMessage());

        resp.setPassCount(0);
        resp.setWarnCount(0);
        resp.setBlockCount(1);
        resp.setVerdict(STATUS_BLOCK);
        resp.setDecision(STATUS_BLOCK);
        resp.setErrorCode(UqmsErrorCode.S003.getCode());
        resp.setSummary("系统保护阻断（Fail-Closed）：底层查询异常或超时（" + UqmsErrorCode.S003.getCode() + "），请稍后重试。");
        return resp;
    }

    private void persistSnapshotSafely(PreflightCheckRequestDTO request, PreflightCheckResponseDTO resp) {
        String snapshotNo = generateSnapshotNo();
        resp.setSnapshotNo(snapshotNo);
        if (precheckSnapshotMapper == null) {
            return;
        }
        try {
            ObjectMapper mapper = resolveObjectMapper();
            PrecheckSnapshot snap = new PrecheckSnapshot();
            snap.setSnapshotNo(snapshotNo);
            snap.setCustomerId(resp.getCustomerId() != null ? resp.getCustomerId() : "UNKNOWN");
            snap.setQuotaId(resp.getQuotaId());
            snap.setProductCode(resp.getProductType());
            snap.setOrigCurrency(resp.getOrigCurrency() != null ? resp.getOrigCurrency() : "CNY");
            snap.setOrigAmt(safe(resp.getRequestAmount()));
            snap.setFxRate(resp.getFxRate() != null ? resp.getFxRate() : BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP));
            snap.setCnyNominalAmt(safe(resp.getCnyNominalAmount()));
            snap.setCnyExposureAmt(safe(resp.getCnyExposureAmount()));
            snap.setCheckDecision(resp.getDecision());
            snap.setRequestJson(mapper.writeValueAsString(request));
            snap.setResultJson(mapper.writeValueAsString(resp));
            snap.setExpiresAt(LocalDateTime.now().plusHours(SNAPSHOT_TTL_HOURS));
            snap.setCreatedBy(request.getOperator() != null && !request.getOperator().isBlank()
                    ? request.getOperator().trim() : "SYSTEM");
            precheckSnapshotMapper.insert(snap);
        } catch (Exception e) {
            log.warn("Failed to persist precheck snapshot {}: {}", snapshotNo, e.getMessage());
        }
    }

    private String generateSnapshotNo() {
        String ts = LocalDateTime.now().format(SNAPSHOT_TS_FMT);
        String rand = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        return "PCK-" + ts + "-" + rand;
    }

    private BigDecimal resolveEffectiveCcf(PreflightCheckRequestDTO request, CreditQuota target) {
        if (request.getCcfRate() != null && request.getCcfRate().compareTo(BigDecimal.ZERO) > 0) {
            return request.getCcfRate();
        }
        if (target.getCcfRate() != null && target.getCcfRate().compareTo(BigDecimal.ZERO) > 0) {
            return target.getCcfRate();
        }
        return BigDecimal.ONE.setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal resolveAvailableExposure(CreditQuota target, BigDecimal legacyAvailable) {
        boolean hasLedgerExposure = target.getAvailableExposure() != null
                && (target.getExposureLimitAmt() != null
                || target.getConfirmedExposure() != null
                || target.getPreOccupiedExposure() != null
                || target.getExposureOccupied() != null);
        if (hasLedgerExposure) {
            return target.getAvailableExposure();
        }
        return legacyAvailable;
    }

    private ExposureBasisMode normalizeBasisMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return ExposureBasisMode.CONFIRMED_ONLY;
        }
        if ("WITH_EXPECTED".equalsIgnoreCase(raw.trim())) {
            return ExposureBasisMode.WITH_EXPECTED;
        }
        return ExposureBasisMode.CONFIRMED_ONLY;
    }

    private ObjectMapper resolveObjectMapper() {
        if (objectMapper != null) {
            return objectMapper;
        }
        ObjectMapper om = new ObjectMapper();
        om.registerModule(new JavaTimeModule());
        return om;
    }

    private java.util.Optional<CreditQuota> findSiblingDonor(CreditQuota target, BigDecimal needed) {
        List<CreditQuota> siblings = creditQuotaMapper.selectByParentQuotaId(target.getParentQuotaId());
        if (siblings == null || siblings.isEmpty()) {
            return java.util.Optional.empty();
        }
        return siblings.stream()
                .filter(s -> !s.getQuotaId().equals(target.getQuotaId()))
                .filter(s -> "ACTIVE".equals(s.getQuotaStatus()))
                .filter(s -> safe(s.getAvailableQuota()).compareTo(needed) >= 0)
                .sorted((a, b) -> safe(b.getAvailableQuota()).compareTo(safe(a.getAvailableQuota())))
                .findFirst();
    }

    private CreditQuota resolveTargetQuota(PreflightCheckRequestDTO request, String action) {
        QuotaOpMode opMode = resolveOpMode(action);
        DataRealm realm = DataRealm.fromStringOrDefault(request.getRealm());
        String currency = (request.getOrigCurrency() != null && !request.getOrigCurrency().isBlank())
                ? request.getOrigCurrency() : null;
        return getQuotaResolver().resolve(
                opMode, realm, request.getQuotaId(),
                request.getCustomerId(), normalizeProductType(request.getProductType()), currency);
    }

    private static final java.util.Map<String, String> PRODUCT_ALIAS_MAP = java.util.Map.ofEntries(
            java.util.Map.entry("流动资金贷款", "WORKING_CAPITAL"),
            java.util.Map.entry("流贷", "WORKING_CAPITAL"),
            java.util.Map.entry("综合授信", "CREDIT_LINE"),
            java.util.Map.entry("贸易融资", "TRADE_FINANCE"),
            java.util.Map.entry("担保额度", "GUARANTEE_QUOTA"),
            java.util.Map.entry("固定资产贷款", "FIXED_ASSET_LOAN"),
            java.util.Map.entry("固贷", "FIXED_ASSET_LOAN"),
            java.util.Map.entry("银行承兑汇票", "BANK_ACCEPTANCE"),
            java.util.Map.entry("银票", "BANK_ACCEPTANCE")
    );

    static String normalizeProductType(String raw) {
        if (raw == null || raw.isBlank()) {
            return raw;
        }
        String trimmed = raw.trim();
        return PRODUCT_ALIAS_MAP.getOrDefault(trimmed, trimmed);
    }

    private QuotaResolver getQuotaResolver() {
        if (quotaResolver != null) {
            return quotaResolver;
        }
        return new QuotaResolver(creditQuotaMapper, customerInfoMapper, simEnabled);
    }

    private QuotaOpMode resolveOpMode(String action) {
        if (action == null) {
            return QuotaOpMode.NEW_OCCUPY;
        }
        return switch (action.toUpperCase()) {
            case "RELEASE", "REPAY", "MARGIN_SETTLE" -> QuotaOpMode.RISK_REDUCE;
            case "PASSIVE_BOOK", "PAD_CONVERSION", "INTEREST_CAPITALIZATION", "JUDICIAL" -> QuotaOpMode.PASSIVE_BOOK;
            case "QUERY" -> QuotaOpMode.QUERY;
            default -> QuotaOpMode.NEW_OCCUPY;
        };
    }

    private String extractUqmsCode(String message, String fallback) {
        if (message == null) {
            return fallback;
        }
        if (message.contains(UqmsErrorCode.B003.getCode())) {
            return UqmsErrorCode.B003.getCode();
        }
        if (message.contains(UqmsErrorCode.B002.getCode())) {
            return UqmsErrorCode.B002.getCode();
        }
        if (message.contains(UqmsErrorCode.B001.getCode())) {
            return UqmsErrorCode.B001.getCode();
        }
        return fallback;
    }

    private List<CreditQuota> collectAncestors(CreditQuota quota) {
        List<CreditQuota> ancestors = new ArrayList<>();
        if (quota == null || quota.getParentQuotaId() == null) {
            return ancestors;
        }
        Set<Long> visited = new HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                break;
            }
            ancestors.add(parent);
            parentId = parent.getParentQuotaId();
        }
        return ancestors;
    }

    private boolean isPreAllocatedQuota(CreditQuota quota) {
        if (quota == null || quota.getQuotaId() == null || quotaUsageDetailMapper == null) {
            return false;
        }
        List<QuotaUsageDetail> details = quotaUsageDetailMapper.selectByQuotaId(quota.getQuotaId());
        if (details == null || details.isEmpty()) {
            return false;
        }
        return details.stream().anyMatch(d -> "GROUP_QUOTA_DISTRIBUTE".equals(d.getBusinessType()));
    }

    private ProductQuotaConfigDTO resolveProductConfig(String productType) {
        if (productQuotaConfigService == null || productType == null || productType.isBlank()) {
            return null;
        }
        return productQuotaConfigService.getByCode(productType);
    }

    private String resolveCustomerName(String customerId) {
        if (customerInfoMapper == null || customerId == null) {
            return customerId;
        }
        CustomerInfo info = customerInfoMapper.selectById(customerId);
        return info != null && info.getCustomerName() != null ? info.getCustomerName() : customerId;
    }

    private String checkValidity(CreditQuota quota) {
        LocalDateTime now = LocalDateTime.now();
        if (quota.getEffectiveDate() != null && now.isBefore(quota.getEffectiveDate())) {
            return "尚未到达生效日期";
        }
        if (quota.getExpireDate() != null && now.isAfter(quota.getExpireDate())) {
            return "已超过到期日期";
        }
        return null;
    }

    private void addRule(PreflightCheckResponseDTO resp, String code, String name, String current,
                         String threshold, String projected, String status, String errorCode, String message) {
        RuleCheckItem item = new RuleCheckItem();
        item.setRuleCode(code);
        item.setRuleName(name);
        item.setCurrentValue(current);
        item.setThresholdAndSource(threshold);
        item.setProjectedValue(projected);
        item.setStatus(status);
        item.setErrorCode(errorCode);
        item.setMessage(message);
        resp.getRules().add(item);
    }

    private void addSuggestion(PreflightCheckResponseDTO resp, String type, String title, String detail,
                               BigDecimal recommendedAmount, Long relatedQuotaId, String relatedCustomerId,
                               String actionLabel) {
        ActionSuggestion s = new ActionSuggestion();
        s.setType(type);
        s.setTitle(title);
        s.setDetail(detail);
        s.setRecommendedAmount(recommendedAmount);
        s.setRelatedQuotaId(relatedQuotaId);
        s.setRelatedCustomerId(relatedCustomerId);
        s.setActionLabel(actionLabel);
        resp.getSuggestions().add(s);
    }

    private void finalizeVerdict(PreflightCheckResponseDTO resp) {
        int pass = 0, conditional = 0, warn = 0, block = 0;
        String firstBlockCode = null;
        for (RuleCheckItem item : resp.getRules()) {
            if (STATUS_BLOCK.equals(item.getStatus())) {
                block++;
                if (firstBlockCode == null && item.getErrorCode() != null) {
                    firstBlockCode = item.getErrorCode();
                }
            } else if (STATUS_CONDITIONAL_PASS.equals(item.getStatus())) {
                conditional++;
            } else if (STATUS_WARN.equals(item.getStatus())) {
                warn++;
            } else {
                pass++;
            }
        }
        resp.setPassCount(pass);
        resp.setWarnCount(warn);
        resp.setBlockCount(block);
        resp.setErrorCode(firstBlockCode);
        if (block > 0) {
            resp.setVerdict(STATUS_BLOCK);
            resp.setDecision(STATUS_BLOCK);
            resp.setSummary("预检阻断：共发现 " + block + " 项硬性阻断、" + warn + " 项关注提示，当前条件无法直接提交正式交易。");
        } else if (conditional > 0) {
            resp.setVerdict(STATUS_CONDITIONAL_PASS);
            resp.setDecision(STATUS_CONDITIONAL_PASS);
            resp.setSummary("有条件通过（CONDITIONAL_PASS）：计入预计释放/回笼金额后敞口满足要求，正式落地前需确认实占口径。");
        } else if (warn > 0) {
            resp.setVerdict(STATUS_WARN);
            resp.setDecision(STATUS_WARN);
            resp.setSummary("预检提示：硬性规则全部通过，但有 " + warn + " 项软性风控提示需在审批前关注。");
        } else {
            resp.setVerdict(STATUS_PASS);
            resp.setDecision(STATUS_PASS);
            resp.setSummary("预检通过：全部 " + pass + " 项额度余额、产品规则与多层管控校验均已满足。");
        }
    }

    private boolean isOccupyLike(String action) {
        return "OCCUPY".equals(action) || "PRE_OCCUPY".equals(action);
    }

    private String normalizeAction(String raw) {
        if (raw == null || raw.isBlank()) {
            return "OCCUPY";
        }
        return raw.trim().toUpperCase();
    }

    private String levelLabel(String level) {
        if ("GROUP".equalsIgnoreCase(level)) return "集团";
        if ("CUSTOMER".equalsIgnoreCase(level)) return "客户";
        if ("PRODUCT".equalsIgnoreCase(level)) return "产品";
        return level == null ? "额度" : level;
    }

    private String formatDateRange(CreditQuota quota) {
        String eff = quota.getEffectiveDate() != null ? quota.getEffectiveDate().toLocalDate().toString() : "不限";
        String exp = quota.getExpireDate() != null ? quota.getExpireDate().toLocalDate().toString() : "长期";
        return eff + " ~ " + exp;
    }

    private BigDecimal safe(BigDecimal val) {
        return val == null ? BigDecimal.ZERO : val;
    }

    private String fmt(BigDecimal val) {
        return safe(val).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private void populateLayerEvaluation(CreditQuota target, PreflightCheckResponseDTO resp) {
        if (target == null || resp == null) {
            return;
        }
        CreditQuota parent = target.getParentQuotaId() != null ? creditQuotaMapper.selectById(target.getParentQuotaId()) : null;
        CreditQuota grandParent = (parent != null && parent.getParentQuotaId() != null)
                ? creditQuotaMapper.selectById(parent.getParentQuotaId()) : null;

        List<CreditQuota> siblings = (target.getParentQuotaId() != null)
                ? creditQuotaMapper.selectByParentQuotaId(target.getParentQuotaId())
                : java.util.Collections.emptyList();

        BigDecimal reqExp = resp.getCnyExposureAmount() != null ? resp.getCnyExposureAmount() : safe(resp.getRequestAmount());
        PreflightLayerEvaluator.EvaluationSummary summary = PreflightLayerEvaluator.evaluate(
                new PreflightLayerEvaluator.EvaluationContext(
                        target,
                        null,
                        parent,
                        grandParent,
                        reqExp,
                        false,
                        siblings,
                        LocalDate.now()));
        resp.setLayerResults(summary.layers());
        if (!summary.allPassed()) {
            resp.setBlockedLayer(summary.blockedLayerName());
            resp.setBlockedShortfall(summary.blockedShortfall());
        }
    }
}
