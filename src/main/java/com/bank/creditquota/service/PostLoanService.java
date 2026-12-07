package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.entity.CollectionRecord;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GuaranteeCollateral;
import com.bank.creditquota.entity.LoanClassification;
import com.bank.creditquota.entity.OverdueRecord;
import com.bank.creditquota.entity.PostLoanInspection;
import com.bank.creditquota.entity.QuotaAnnualReview;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CollectionRecordMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.CustomerInfoMapper;
import com.bank.creditquota.mapper.GuaranteeCollateralMapper;
import com.bank.creditquota.mapper.LoanClassificationMapper;
import com.bank.creditquota.mapper.OverdueRecordMapper;
import com.bank.creditquota.mapper.PostLoanInspectionMapper;
import com.bank.creditquota.mapper.QuotaAnnualReviewMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 贷后管理服务：押品台账、贷后检查、五级分类、逾期催收、额度年审。
 *
 * <p>业务口径：</p>
 * <ul>
 *   <li>押品可担保额度 = 评估价值 × 抵押率；担保覆盖率 = 担保债权 / 评估价值</li>
 *   <li>五级分类拨备率：正常 1%、关注 2%、次级 25%、可疑 50%、损失 100%</li>
 *   <li>贷后检查结论为关注/风险或存在风险信号时自动生成风险预警</li>
 *   <li>逾期超过 90 天自动生成风险预警；催收结果全额收回后关闭逾期记录</li>
 *   <li>额度年审核定后按核定额度更新授信总量，且不得低于已用额度</li>
 * </ul>
 */
@Service
public class PostLoanService {

    /** 五级分类标准拨备率（%） */
    private static final Map<String, BigDecimal> PROVISION_RATES = Map.of(
        "NORMAL", new BigDecimal("1.00"),
        "WATCH", new BigDecimal("2.00"),
        "SUBSTANDARD", new BigDecimal("25.00"),
        "DOUBTFUL", new BigDecimal("50.00"),
        "LOSS", new BigDecimal("100.00")
    );

    private static final List<String> FIVE_LEVELS =
        List.of("NORMAL", "WATCH", "SUBSTANDARD", "DOUBTFUL", "LOSS");

    private final GuaranteeCollateralMapper collateralMapper;
    private final PostLoanInspectionMapper inspectionMapper;
    private final LoanClassificationMapper classificationMapper;
    private final OverdueRecordMapper overdueMapper;
    private final CollectionRecordMapper collectionMapper;
    private final QuotaAnnualReviewMapper reviewMapper;
    private final CustomerInfoMapper customerInfoMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final RiskWarningMapper riskWarningMapper;

    public PostLoanService(GuaranteeCollateralMapper collateralMapper,
                           PostLoanInspectionMapper inspectionMapper,
                           LoanClassificationMapper classificationMapper,
                           OverdueRecordMapper overdueMapper,
                           CollectionRecordMapper collectionMapper,
                           QuotaAnnualReviewMapper reviewMapper,
                           CustomerInfoMapper customerInfoMapper,
                           CreditQuotaMapper creditQuotaMapper,
                           RiskWarningMapper riskWarningMapper) {
        this.collateralMapper = collateralMapper;
        this.inspectionMapper = inspectionMapper;
        this.classificationMapper = classificationMapper;
        this.overdueMapper = overdueMapper;
        this.collectionMapper = collectionMapper;
        this.reviewMapper = reviewMapper;
        this.customerInfoMapper = customerInfoMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.riskWarningMapper = riskWarningMapper;
    }

    // ==================== 押品/担保 ====================

    public PageResult<GuaranteeCollateral> pageCollaterals(int pageNum, int pageSize, String customerId,
                                                           String collateralType, String status, String keyword) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        List<GuaranteeCollateral> list = collateralMapper.selectPage((page - 1) * size, size,
            blankToNull(customerId), blankToNull(collateralType), blankToNull(status), blankToNull(keyword));
        long total = collateralMapper.countPage(blankToNull(customerId), blankToNull(collateralType),
            blankToNull(status), blankToNull(keyword));
        Map<String, String> names = customerNames();
        list.forEach(item -> enrichCollateral(item, names));
        return new PageResult<>(list, total, page, size);
    }

    public GuaranteeCollateral getCollateral(Long collateralId) {
        GuaranteeCollateral item = collateralMapper.selectById(collateralId);
        if (item == null) {
            throw new BusinessException(404, "押品不存在");
        }
        enrichCollateral(item, customerNames());
        return item;
    }

    public GuaranteeCollateral createCollateral(GuaranteeCollateral record) {
        validateCollateral(record, true);
        if (isBlank(record.getCollateralNo())) {
            record.setCollateralNo(generateNo("GUA"));
        }
        record.setCreatedTime(LocalDateTime.now());
        collateralMapper.insert(record);
        return getCollateral(record.getCollateralId());
    }

    public GuaranteeCollateral updateCollateral(Long collateralId, GuaranteeCollateral record) {
        GuaranteeCollateral existing = collateralMapper.selectById(collateralId);
        if (existing == null) {
            throw new BusinessException(404, "押品不存在");
        }
        record.setCollateralId(collateralId);
        validateCollateral(record, false);
        record.setUpdatedTime(LocalDateTime.now());
        collateralMapper.updateById(record);
        return getCollateral(collateralId);
    }

    public void deleteCollateral(Long collateralId) {
        if (collateralMapper.selectById(collateralId) == null) {
            throw new BusinessException(404, "押品不存在");
        }
        collateralMapper.deleteById(collateralId);
    }

    private void validateCollateral(GuaranteeCollateral record, boolean create) {
        if (create || record.getCustomerId() != null) {
            requireCustomer(record.getCustomerId());
        }
        if (record.getCollateralName() != null && record.getCollateralName().isBlank()) {
            throw new BusinessException("押品名称不能为空");
        }
        if (record.getCollateralType() == null || record.getCollateralType().isBlank()) {
            throw new BusinessException("押品类型不能为空");
        }
        if (record.getAppraisedValue() == null || record.getAppraisedValue().signum() < 0) {
            throw new BusinessException("评估价值不能为空且不能为负");
        }
        if (record.getMortgageRate() == null
                || record.getMortgageRate().signum() < 0
                || record.getMortgageRate().compareTo(new BigDecimal("100")) > 0) {
            throw new BusinessException("抵押率应在 0-100 之间");
        }
        if (record.getGuaranteedAmount() == null) {
            record.setGuaranteedAmount(BigDecimal.ZERO);
        }
        if (record.getCurrency() == null || record.getCurrency().isBlank()) {
            record.setCurrency("CNY");
        }
        if (record.getStatus() == null || record.getStatus().isBlank()) {
            record.setStatus("VALID");
        }
        if (record.getRegisterStatus() == null || record.getRegisterStatus().isBlank()) {
            record.setRegisterStatus("UNREGISTERED");
        }
    }

    private void enrichCollateral(GuaranteeCollateral item, Map<String, String> names) {
        item.setCustomerName(names.getOrDefault(item.getCustomerId(), item.getCustomerId()));
        BigDecimal appraised = item.getAppraisedValue() == null ? BigDecimal.ZERO : item.getAppraisedValue();
        BigDecimal rate = item.getMortgageRate() == null ? BigDecimal.ZERO : item.getMortgageRate();
        item.setAvailableGuaranteeAmount(appraised.multiply(rate)
            .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP));
        item.setCoverageRate(guaranteedCoverage(item.getGuaranteedAmount(), appraised));
    }

    /** 担保覆盖率（%），评估价值为 0 时返回 0 */
    public static BigDecimal guaranteedCoverage(BigDecimal guaranteedAmount, BigDecimal appraisedValue) {
        if (guaranteedAmount == null || appraisedValue == null || appraisedValue.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return guaranteedAmount.multiply(new BigDecimal("100"))
            .divide(appraisedValue, 2, RoundingMode.HALF_UP);
    }

    // ==================== 贷后检查 ====================

    public PageResult<PostLoanInspection> pageInspections(int pageNum, int pageSize, String customerId,
                                                          String status, String inspectionType, String keyword) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        List<PostLoanInspection> list = inspectionMapper.selectPage((page - 1) * size, size,
            blankToNull(customerId), blankToNull(status), blankToNull(inspectionType), blankToNull(keyword));
        long total = inspectionMapper.countPage(blankToNull(customerId), blankToNull(status),
            blankToNull(inspectionType), blankToNull(keyword));
        Map<String, String> names = customerNames();
        list.forEach(item -> enrichInspection(item, names));
        return new PageResult<>(list, total, page, size);
    }

    public PostLoanInspection getInspection(Long inspectionId) {
        PostLoanInspection item = inspectionMapper.selectById(inspectionId);
        if (item == null) {
            throw new BusinessException(404, "贷后检查记录不存在");
        }
        enrichInspection(item, customerNames());
        return item;
    }

    public PostLoanInspection createInspection(PostLoanInspection record) {
        requireCustomer(record.getCustomerId());
        if (isBlank(record.getInspectionNo())) {
            record.setInspectionNo(generateNo("PLI"));
        }
        if (record.getInspectionType() == null || record.getInspectionType().isBlank()) {
            record.setInspectionType("REGULAR");
        }
        if (record.getInspectionMethod() == null || record.getInspectionMethod().isBlank()) {
            record.setInspectionMethod("OFFSITE");
        }
        if (record.getPlannedDate() == null) {
            record.setPlannedDate(LocalDate.now());
        }
        if (record.getStatus() == null || record.getStatus().isBlank()) {
            record.setStatus("PLANNED");
        }
        record.setCreatedTime(LocalDateTime.now());
        inspectionMapper.insert(record);
        return getInspection(record.getInspectionId());
    }

    public PostLoanInspection updateInspection(Long inspectionId, PostLoanInspection record) {
        if (inspectionMapper.selectById(inspectionId) == null) {
            throw new BusinessException(404, "贷后检查记录不存在");
        }
        record.setInspectionId(inspectionId);
        record.setUpdatedTime(LocalDateTime.now());
        inspectionMapper.updateById(record);
        return getInspection(inspectionId);
    }

    /** 完成检查：记录结论、风险信号与整改要求；存在风险时自动生成预警 */
    @Transactional
    public PostLoanInspection completeInspection(Long inspectionId, PostLoanInspection payload) {
        PostLoanInspection inspection = inspectionMapper.selectById(inspectionId);
        if (inspection == null) {
            throw new BusinessException(404, "贷后检查记录不存在");
        }
        if ("COMPLETED".equals(inspection.getStatus())) {
            throw new BusinessException("该检查已完成，不能重复提交");
        }
        String conclusion = payload.getConclusion();
        if (conclusion == null || conclusion.isBlank()) {
            throw new BusinessException("请选择检查结论");
        }
        if (!List.of("NORMAL", "ATTENTION", "RISK").contains(conclusion)) {
            throw new BusinessException("检查结论不合法");
        }
        inspection.setActualDate(payload.getActualDate() != null ? payload.getActualDate() : LocalDate.now());
        inspection.setInspector(payload.getInspector() != null ? payload.getInspector() : inspection.getInspector());
        inspection.setConclusion(conclusion);
        inspection.setRiskSignals(payload.getRiskSignals());
        inspection.setRectification(payload.getRectification());
        inspection.setRemark(payload.getRemark() != null ? payload.getRemark() : inspection.getRemark());
        if (payload.getNextInspectionDate() != null) {
            inspection.setNextInspectionDate(payload.getNextInspectionDate());
        } else if (inspection.getNextInspectionDate() == null) {
            inspection.setNextInspectionDate(inspection.getActualDate().plusMonths(3));
        }
        inspection.setStatus("COMPLETED");
        inspection.setUpdatedBy(payload.getUpdatedBy());
        inspection.setUpdatedTime(LocalDateTime.now());
        inspectionMapper.updateById(inspection);

        if (!"NORMAL".equals(conclusion) || !isBlank(inspection.getRiskSignals())) {
            createAutoWarning(inspection.getCustomerId(), "AUTO_INSPECT_" + inspectionId,
                "贷后检查风险提示：" + ("RISK".equals(conclusion) ? "高风险" : "需关注"),
                "贷后检查[" + inspection.getInspectionNo() + "]结论为" + conclusion
                    + (isBlank(inspection.getRiskSignals()) ? "" : "，风险信号：" + inspection.getRiskSignals()),
                "RISK".equals(conclusion) ? "HIGH" : "MEDIUM");
        }
        return getInspection(inspectionId);
    }

    public void deleteInspection(Long inspectionId) {
        if (inspectionMapper.selectById(inspectionId) == null) {
            throw new BusinessException(404, "贷后检查记录不存在");
        }
        inspectionMapper.deleteById(inspectionId);
    }

    private void enrichInspection(PostLoanInspection item, Map<String, String> names) {
        item.setCustomerName(names.getOrDefault(item.getCustomerId(), item.getCustomerId()));
        item.setOverdue("PLANNED".equals(item.getStatus())
            && item.getPlannedDate() != null
            && item.getPlannedDate().isBefore(LocalDate.now()));
    }

    // ==================== 五级分类 ====================

    public PageResult<LoanClassification> pageClassifications(int pageNum, int pageSize, String customerId,
                                                              String fiveLevel, String status, String keyword) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        List<LoanClassification> list = classificationMapper.selectPage((page - 1) * size, size,
            blankToNull(customerId), blankToNull(fiveLevel), blankToNull(status), blankToNull(keyword));
        long total = classificationMapper.countPage(blankToNull(customerId), blankToNull(fiveLevel),
            blankToNull(status), blankToNull(keyword));
        Map<String, String> names = customerNames();
        list.forEach(item -> item.setCustomerName(names.getOrDefault(item.getCustomerId(), item.getCustomerId())));
        return new PageResult<>(list, total, page, size);
    }

    public LoanClassification getClassification(Long classificationId) {
        LoanClassification item = classificationMapper.selectById(classificationId);
        if (item == null) {
            throw new BusinessException(404, "五级分类记录不存在");
        }
        item.setCustomerName(customerNames().getOrDefault(item.getCustomerId(), item.getCustomerId()));
        return item;
    }

    public LoanClassification createClassification(LoanClassification record) {
        requireCustomer(record.getCustomerId());
        validateClassification(record);
        if (record.getClassificationDate() == null) {
            record.setClassificationDate(LocalDate.now());
        }
        if (record.getStatus() == null || record.getStatus().isBlank()) {
            record.setStatus("DRAFT");
        }
        record.setCreatedTime(LocalDateTime.now());
        classificationMapper.insert(record);
        return getClassification(record.getClassificationId());
    }

    public LoanClassification updateClassification(Long classificationId, LoanClassification record) {
        if (classificationMapper.selectById(classificationId) == null) {
            throw new BusinessException(404, "五级分类记录不存在");
        }
        record.setClassificationId(classificationId);
        if (record.getFiveLevel() != null || record.getExposureAmount() != null) {
            LoanClassification merged = classificationMapper.selectById(classificationId);
            if (record.getFiveLevel() == null) {
                record.setFiveLevel(merged.getFiveLevel());
            }
            if (record.getExposureAmount() == null) {
                record.setExposureAmount(merged.getExposureAmount());
            }
            validateClassification(record);
        }
        record.setUpdatedTime(LocalDateTime.now());
        classificationMapper.updateById(record);
        return getClassification(classificationId);
    }

    public LoanClassification confirmClassification(Long classificationId, String operator) {
        LoanClassification item = classificationMapper.selectById(classificationId);
        if (item == null) {
            throw new BusinessException(404, "五级分类记录不存在");
        }
        item.setStatus("CONFIRMED");
        item.setUpdatedBy(operator);
        item.setUpdatedTime(LocalDateTime.now());
        classificationMapper.updateById(item);
        return getClassification(classificationId);
    }

    public void deleteClassification(Long classificationId) {
        if (classificationMapper.selectById(classificationId) == null) {
            throw new BusinessException(404, "五级分类记录不存在");
        }
        classificationMapper.deleteById(classificationId);
    }

    private void validateClassification(LoanClassification record) {
        if (record.getFiveLevel() == null || !FIVE_LEVELS.contains(record.getFiveLevel())) {
            throw new BusinessException("五级分类必须为 NORMAL/WATCH/SUBSTANDARD/DOUBTFUL/LOSS");
        }
        if (record.getExposureAmount() == null || record.getExposureAmount().signum() < 0) {
            throw new BusinessException("风险暴露金额不能为空且不能为负");
        }
        BigDecimal rate = PROVISION_RATES.get(record.getFiveLevel());
        record.setProvisionRate(rate);
        record.setProvisionAmount(record.getExposureAmount().multiply(rate)
            .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP));
    }

    /** 标准拨备率（%），非法分类返回 0 */
    public static BigDecimal provisionRateOf(String fiveLevel) {
        return PROVISION_RATES.getOrDefault(fiveLevel, BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
    }

    // ==================== 逾期与催收 ====================

    public PageResult<OverdueRecord> pageOverdues(int pageNum, int pageSize, String customerId,
                                                  String collectionStatus, String status, String keyword) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        List<OverdueRecord> list = overdueMapper.selectPage((page - 1) * size, size,
            blankToNull(customerId), blankToNull(collectionStatus), blankToNull(status), blankToNull(keyword));
        long total = overdueMapper.countPage(blankToNull(customerId), blankToNull(collectionStatus),
            blankToNull(status), blankToNull(keyword));
        Map<String, String> names = customerNames();
        list.forEach(item -> item.setCustomerName(names.getOrDefault(item.getCustomerId(), item.getCustomerId())));
        return new PageResult<>(list, total, page, size);
    }

    public OverdueRecord getOverdue(Long overdueId) {
        OverdueRecord item = overdueMapper.selectById(overdueId);
        if (item == null) {
            throw new BusinessException(404, "逾期记录不存在");
        }
        item.setCustomerName(customerNames().getOrDefault(item.getCustomerId(), item.getCustomerId()));
        return item;
    }

    @Transactional
    public OverdueRecord createOverdue(OverdueRecord record) {
        requireCustomer(record.getCustomerId());
        if (record.getOverduePrincipal() == null || record.getOverduePrincipal().signum() <= 0) {
            throw new BusinessException("逾期本金必须大于 0");
        }
        if (record.getOverdueStartDate() == null) {
            record.setOverdueStartDate(LocalDate.now());
        }
        if (record.getOverdueInterest() == null) {
            record.setOverdueInterest(BigDecimal.ZERO);
        }
        if (record.getRecoveredAmount() == null) {
            record.setRecoveredAmount(BigDecimal.ZERO);
        }
        if (record.getCurrency() == null || record.getCurrency().isBlank()) {
            record.setCurrency("CNY");
        }
        record.setOverdueDays(overdueDays(record.getOverdueStartDate()));
        if (record.getCollectionStatus() == null || record.getCollectionStatus().isBlank()) {
            record.setCollectionStatus("PENDING");
        }
        record.setStatus("OPEN");
        record.setCreatedTime(LocalDateTime.now());
        overdueMapper.insert(record);

        if (record.getOverdueDays() > 90) {
            createAutoWarning(record.getCustomerId(), "AUTO_OVERDUE_" + record.getOverdueId(),
                "逾期超过 90 天", "借据[" + (record.getLoanNo() == null ? record.getOverdueId() : record.getLoanNo())
                    + "]已逾期 " + record.getOverdueDays() + " 天，逾期本金 " + record.getOverduePrincipal()
                    + " 元，请启动催收与资产保全。", "CRITICAL");
        }
        return getOverdue(record.getOverdueId());
    }

    public OverdueRecord updateOverdue(Long overdueId, OverdueRecord record) {
        OverdueRecord existing = overdueMapper.selectById(overdueId);
        if (existing == null) {
            throw new BusinessException(404, "逾期记录不存在");
        }
        record.setOverdueId(overdueId);
        if (record.getOverdueStartDate() != null) {
            record.setOverdueDays(overdueDays(record.getOverdueStartDate()));
        }
        record.setUpdatedTime(LocalDateTime.now());
        overdueMapper.updateById(record);
        return getOverdue(overdueId);
    }

    @Transactional
    public CollectionRecord addCollection(Long overdueId, CollectionRecord record) {
        OverdueRecord overdue = overdueMapper.selectById(overdueId);
        if (overdue == null) {
            throw new BusinessException(404, "逾期记录不存在");
        }
        if (record.getResult() == null || record.getResult().isBlank()) {
            throw new BusinessException("请选择催收结果");
        }
        LocalDateTime now = LocalDateTime.now();
        record.setOverdueId(overdueId);
        record.setCollectionTime(now);
        record.setCreatedTime(now);
        collectionMapper.insert(record);

        overdue.setCollectionMethod(record.getCollectionMethod());
        overdue.setCollector(record.getCollector());
        overdue.setLastCollectionTime(now);
        overdue.setCollectionNote(record.getNote());
        overdue.setCollectionStatus(collectionStatusOf(record.getResult()));
        BigDecimal total = safe(overdue.getOverduePrincipal()).add(safe(overdue.getOverdueInterest()));
        BigDecimal recovered = safe(overdue.getRecoveredAmount());
        if ("FULL".equals(record.getResult()) || recovered.compareTo(total) >= 0) {
            overdue.setStatus("CLOSED");
            overdue.setCollectionStatus("RECOVERED");
        }
        overdue.setUpdatedTime(now);
        overdueMapper.updateById(overdue);
        return record;
    }

    public List<CollectionRecord> collections(Long overdueId) {
        if (overdueMapper.selectById(overdueId) == null) {
            throw new BusinessException(404, "逾期记录不存在");
        }
        return collectionMapper.selectByOverdueId(overdueId);
    }

    public void deleteOverdue(Long overdueId) {
        if (overdueMapper.selectById(overdueId) == null) {
            throw new BusinessException(404, "逾期记录不存在");
        }
        overdueMapper.deleteById(overdueId);
    }

    /** 逾期天数：起始日到今天，未来日期按 0 计 */
    public static int overdueDays(LocalDate startDate) {
        if (startDate == null) {
            return 0;
        }
        long days = ChronoUnit.DAYS.between(startDate, LocalDate.now());
        return days < 0 ? 0 : (int) days;
    }

    private String collectionStatusOf(String result) {
        switch (result) {
            case "FULL": return "RECOVERED";
            case "PROMISE": return "PROMISED";
            case "PARTIAL": return "CONTACTED";
            case "REFUSED":
            case "NO_ANSWER": return "CONTACTED";
            default: return "CONTACTED";
        }
    }

    // ==================== 额度年审 ====================

    public PageResult<QuotaAnnualReview> pageReviews(int pageNum, int pageSize, String customerId,
                                                     String status, Integer reviewYear, String keyword) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        List<QuotaAnnualReview> list = reviewMapper.selectPage((page - 1) * size, size,
            blankToNull(customerId), blankToNull(status), reviewYear, blankToNull(keyword));
        long total = reviewMapper.countPage(blankToNull(customerId), blankToNull(status), reviewYear,
            blankToNull(keyword));
        Map<String, String> names = customerNames();
        list.forEach(item -> item.setCustomerName(names.getOrDefault(item.getCustomerId(), item.getCustomerId())));
        return new PageResult<>(list, total, page, size);
    }

    public QuotaAnnualReview getReview(Long reviewId) {
        QuotaAnnualReview item = reviewMapper.selectById(reviewId);
        if (item == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        item.setCustomerName(customerNames().getOrDefault(item.getCustomerId(), item.getCustomerId()));
        return item;
    }

    public QuotaAnnualReview createReview(QuotaAnnualReview record) {
        requireCustomer(record.getCustomerId());
        if (record.getQuotaId() == null) {
            throw new BusinessException("请选择需要年审的额度");
        }
        CreditQuota quota = creditQuotaMapper.selectById(record.getQuotaId());
        if (quota == null) {
            throw new BusinessException(404, "额度不存在");
        }
        if (!quota.getCustomerId().equals(record.getCustomerId())) {
            throw new BusinessException("额度与客户不匹配");
        }
        if (record.getReviewYear() == null) {
            record.setReviewYear(LocalDate.now().getYear());
        }
        if (reviewMapper.countByQuotaAndYear(record.getQuotaId(), record.getReviewYear()) > 0) {
            throw new BusinessException("该额度本年度已存在年审记录");
        }
        if (record.getCurrentTotalQuota() == null) {
            record.setCurrentTotalQuota(quota.getTotalQuota());
        }
        if (record.getReviewNo() == null || record.getReviewNo().isBlank()) {
            record.setReviewNo(generateNo("ARY"));
        }
        if (record.getStatus() == null || record.getStatus().isBlank()) {
            record.setStatus("DRAFT");
        }
        if (record.getReviewDate() == null) {
            record.setReviewDate(LocalDate.now());
        }
        record.setCreatedTime(LocalDateTime.now());
        reviewMapper.insert(record);
        return getReview(record.getReviewId());
    }

    public QuotaAnnualReview updateReview(Long reviewId, QuotaAnnualReview record) {
        QuotaAnnualReview existing = reviewMapper.selectById(reviewId);
        if (existing == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        if (!"DRAFT".equals(existing.getStatus())) {
            throw new BusinessException("仅草稿状态可修改");
        }
        record.setReviewId(reviewId);
        record.setUpdatedTime(LocalDateTime.now());
        reviewMapper.updateById(record);
        return getReview(reviewId);
    }

    public QuotaAnnualReview submitReview(Long reviewId) {
        QuotaAnnualReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        if (!"DRAFT".equals(review.getStatus())) {
            throw new BusinessException("仅草稿状态可提交");
        }
        review.setStatus("SUBMITTED");
        review.setUpdatedTime(LocalDateTime.now());
        reviewMapper.updateById(review);
        return getReview(reviewId);
    }

    /** 审批通过：按核定额度更新授信总量，且不得低于已用额度 */
    @Transactional
    public QuotaAnnualReview approveReview(Long reviewId, QuotaAnnualReview payload) {
        QuotaAnnualReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        if (!"SUBMITTED".equals(review.getStatus())) {
            throw new BusinessException("仅已提交的年审可审批");
        }
        BigDecimal approved = payload.getApprovedQuota() != null ? payload.getApprovedQuota() : review.getProposedQuota();
        if (approved == null || approved.signum() < 0) {
            throw new BusinessException("核定额度不能为空且不能为负");
        }
        CreditQuota quota = creditQuotaMapper.selectById(review.getQuotaId());
        if (quota == null) {
            throw new BusinessException(404, "额度不存在");
        }
        BigDecimal used = quota.getUsedQuota() == null ? BigDecimal.ZERO : quota.getUsedQuota();
        if (approved.compareTo(used) < 0) {
            throw new BusinessException("核定额度不能低于已用额度 " + used);
        }
        review.setApprovedQuota(approved);
        review.setStatus("APPROVED");
        review.setApproveOpinion(payload.getApproveOpinion());
        review.setReviewer(payload.getReviewer());
        review.setUpdatedTime(LocalDateTime.now());
        reviewMapper.updateById(review);
        updateQuotaTotal(quota.getQuotaId(), approved);
        return getReview(reviewId);
    }

    private void updateQuotaTotal(Long quotaId, BigDecimal total) {
        CreditQuota update = new CreditQuota();
        update.setQuotaId(quotaId);
        update.setTotalQuota(total);
        creditQuotaMapper.updateById(update);
    }

    public QuotaAnnualReview rejectReview(Long reviewId, QuotaAnnualReview payload) {
        QuotaAnnualReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        if (!"SUBMITTED".equals(review.getStatus())) {
            throw new BusinessException("仅已提交的年审可审批");
        }
        review.setStatus("REJECTED");
        review.setApproveOpinion(payload.getApproveOpinion());
        review.setReviewer(payload.getReviewer());
        review.setUpdatedTime(LocalDateTime.now());
        reviewMapper.updateById(review);
        return getReview(reviewId);
    }

    public void deleteReview(Long reviewId) {
        QuotaAnnualReview review = reviewMapper.selectById(reviewId);
        if (review == null) {
            throw new BusinessException(404, "额度年审记录不存在");
        }
        if (!"DRAFT".equals(review.getStatus())) {
            throw new BusinessException("仅草稿状态可删除");
        }
        reviewMapper.deleteById(reviewId);
    }

    // ==================== 贷后总览 ====================

    public Map<String, Object> summary() {
        Map<String, Object> result = new LinkedHashMap<>();

        List<GuaranteeCollateral> collaterals = collateralMapper.selectAll();
        BigDecimal appraised = BigDecimal.ZERO;
        BigDecimal guaranteed = BigDecimal.ZERO;
        long dueSoon = 0;
        LocalDate warnDate = LocalDate.now().plusDays(30);
        for (GuaranteeCollateral item : collaterals) {
            appraised = appraised.add(safe(item.getAppraisedValue()));
            guaranteed = guaranteed.add(safe(item.getGuaranteedAmount()));
            if (item.getRevaluationDueDate() != null && !item.getRevaluationDueDate().isAfter(warnDate)) {
                dueSoon++;
            }
        }
        result.put("collateralCount", collaterals.size());
        result.put("appraisedValue", appraised);
        result.put("guaranteedAmount", guaranteed);
        result.put("guaranteeCoverageRate", guaranteedCoverage(guaranteed, appraised));
        result.put("collateralDueSoon", dueSoon);

        List<PostLoanInspection> inspections = inspectionMapper.selectAll();
        long planned = 0;
        long overdue = 0;
        long riskCount = 0;
        for (PostLoanInspection item : inspections) {
            if ("PLANNED".equals(item.getStatus())) {
                planned++;
                if (item.getPlannedDate() != null && item.getPlannedDate().isBefore(LocalDate.now())) {
                    overdue++;
                }
            }
            if ("ATTENTION".equals(item.getConclusion()) || "RISK".equals(item.getConclusion())) {
                riskCount++;
            }
        }
        result.put("inspectionTotal", inspections.size());
        result.put("inspectionPlanned", planned);
        result.put("inspectionOverdue", overdue);
        result.put("inspectionRisk", riskCount);

        // 五级分类：取每个额度（无额度则每个客户）最新一条
        Map<String, LoanClassification> latest = new HashMap<>();
        for (LoanClassification item : classificationMapper.selectAll()) {
            String key = item.getQuotaId() != null ? "Q" + item.getQuotaId() : "C" + item.getCustomerId();
            LoanClassification current = latest.get(key);
            if (current == null || item.getClassificationId() > current.getClassificationId()) {
                latest.put(key, item);
            }
        }
        Map<String, Long> levelCounts = new LinkedHashMap<>();
        FIVE_LEVELS.forEach(level -> levelCounts.put(level, 0L));
        BigDecimal exposure = BigDecimal.ZERO;
        BigDecimal provision = BigDecimal.ZERO;
        for (LoanClassification item : latest.values()) {
            levelCounts.merge(item.getFiveLevel(), 1L, Long::sum);
            exposure = exposure.add(safe(item.getExposureAmount()));
            provision = provision.add(safe(item.getProvisionAmount()));
        }
        result.put("classificationCounts", levelCounts);
        result.put("classificationTotal", latest.size());
        result.put("exposureAmount", exposure);
        result.put("provisionAmount", provision);

        List<OverdueRecord> overdues = overdueMapper.selectAll();
        long openCount = 0;
        BigDecimal openPrincipal = BigDecimal.ZERO;
        int maxDays = 0;
        for (OverdueRecord item : overdues) {
            if (!"CLOSED".equals(item.getStatus())) {
                openCount++;
                openPrincipal = openPrincipal
                    .add(safe(item.getOverduePrincipal()))
                    .add(safe(item.getOverdueInterest()))
                    .subtract(safe(item.getRecoveredAmount()));
                int days = item.getOverdueDays() != null ? item.getOverdueDays() : overdueDays(item.getOverdueStartDate());
                maxDays = Math.max(maxDays, days);
            }
        }
        result.put("overdueCount", openCount);
        result.put("overduePrincipal", openPrincipal);
        result.put("maxOverdueDays", maxDays);

        List<QuotaAnnualReview> reviews = reviewMapper.selectAll();
        long pendingReviews = reviews.stream().filter(r -> "SUBMITTED".equals(r.getStatus())).count();
        result.put("annualReviewTotal", reviews.size());
        result.put("annualReviewPending", pendingReviews);

        return result;
    }

    // ==================== 公共方法 ====================

    private void createAutoWarning(String customerId, String code, String title, String content, String level) {
        List<RiskWarning> existing = riskWarningMapper.selectByCustomerId(customerId);
        boolean duplicate = existing.stream().anyMatch(w -> code.equals(w.getWarningCode())
            && ("UNHANDLED".equals(w.getWarningStatus()) || "HANDLING".equals(w.getWarningStatus())));
        if (duplicate) {
            return;
        }
        RiskWarning warning = new RiskWarning();
        warning.setCustomerId(customerId);
        warning.setWarningType("POST_LOAN");
        warning.setWarningCode(code);
        warning.setWarningTitle(title);
        warning.setWarningContent(content);
        warning.setRiskLevel(level);
        warning.setWarningStatus("UNHANDLED");
        warning.setWarningDate(LocalDateTime.now());
        warning.setCreatedBy("SYSTEM");
        warning.setCreatedTime(LocalDateTime.now());
        riskWarningMapper.insert(warning);
    }

    private void requireCustomer(String customerId) {
        if (isBlank(customerId)) {
            throw new BusinessException("客户编号不能为空");
        }
        CustomerInfo customer = customerInfoMapper.selectById(customerId);
        if (customer == null) {
            throw new BusinessException(404, "客户不存在");
        }
    }

    private Map<String, String> customerNames() {
        Map<String, String> map = new HashMap<>();
        for (CustomerInfo customer : customerInfoMapper.selectAll()) {
            map.put(customer.getCustomerId(), customer.getCustomerName());
        }
        return map;
    }

    private static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private static String generateNo(String prefix) {
        return prefix + "-" + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
            + "-" + ThreadLocalRandom.current().nextInt(100, 1000);
    }
}
