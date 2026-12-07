package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.entity.CollectionRecord;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.CustomerInfo;
import com.bank.creditquota.entity.GuaranteeCollateral;
import com.bank.creditquota.entity.LoanClassification;
import com.bank.creditquota.entity.OverdueRecord;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 贷后管理核心口径测试：拨备率、担保覆盖率、逾期天数、风险联动与年审约束。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PostLoanServiceTest {

    @Mock private GuaranteeCollateralMapper collateralMapper;
    @Mock private PostLoanInspectionMapper inspectionMapper;
    @Mock private LoanClassificationMapper classificationMapper;
    @Mock private OverdueRecordMapper overdueMapper;
    @Mock private CollectionRecordMapper collectionMapper;
    @Mock private QuotaAnnualReviewMapper reviewMapper;
    @Mock private CustomerInfoMapper customerInfoMapper;
    @Mock private CreditQuotaMapper creditQuotaMapper;
    @Mock private RiskWarningMapper riskWarningMapper;

    @InjectMocks
    private PostLoanService service;

    private void customerExists() {
        CustomerInfo customer = new CustomerInfo();
        customer.setCustomerId("C1");
        customer.setCustomerName("测试客户");
        when(customerInfoMapper.selectById("C1")).thenReturn(customer);
        when(customerInfoMapper.selectAll()).thenReturn(List.of(customer));
    }

    @Test
    void provisionRate_matchesRegulatoryStandard() {
        assertEquals(new BigDecimal("1.00"), PostLoanService.provisionRateOf("NORMAL"));
        assertEquals(new BigDecimal("2.00"), PostLoanService.provisionRateOf("WATCH"));
        assertEquals(new BigDecimal("25.00"), PostLoanService.provisionRateOf("SUBSTANDARD"));
        assertEquals(new BigDecimal("50.00"), PostLoanService.provisionRateOf("DOUBTFUL"));
        assertEquals(new BigDecimal("100.00"), PostLoanService.provisionRateOf("LOSS"));
        assertEquals(0, BigDecimal.ZERO.compareTo(PostLoanService.provisionRateOf("UNKNOWN")));
    }

    @Test
    void createClassification_substandard_computesProvision() {
        customerExists();
        when(classificationMapper.insert(any(LoanClassification.class))).thenAnswer(inv -> {
            LoanClassification record = inv.getArgument(0);
            record.setClassificationId(1L);
            when(classificationMapper.selectById(1L)).thenReturn(record);
            return 1;
        });

        LoanClassification record = new LoanClassification();
        record.setCustomerId("C1");
        record.setFiveLevel("SUBSTANDARD");
        record.setExposureAmount(new BigDecimal("1000000"));

        LoanClassification result = service.createClassification(record);

        assertEquals(new BigDecimal("25.00"), result.getProvisionRate());
        assertEquals(0, new BigDecimal("250000.00").compareTo(result.getProvisionAmount()));
    }

    @Test
    void createClassification_invalidLevel_rejected() {
        customerExists();
        LoanClassification record = new LoanClassification();
        record.setCustomerId("C1");
        record.setFiveLevel("BAD");
        record.setExposureAmount(BigDecimal.TEN);

        assertThrows(BusinessException.class, () -> service.createClassification(record));
        verify(classificationMapper, never()).insert(any());
    }

    @Test
    void guaranteeCoverage_zeroAppraisal_returnsZero() {
        assertEquals(0, BigDecimal.ZERO.compareTo(
            PostLoanService.guaranteedCoverage(BigDecimal.TEN, BigDecimal.ZERO)));
        assertEquals(0, new BigDecimal("50.00")
            .compareTo(PostLoanService.guaranteedCoverage(new BigDecimal("500"), new BigDecimal("1000"))));
    }

    @Test
    void overdueDays_positiveAndFutureSafe() {
        int days = PostLoanService.overdueDays(LocalDate.now().minusDays(10));
        assertEquals(10, days);
        assertEquals(0, PostLoanService.overdueDays(LocalDate.now().plusDays(3)));
        assertEquals(0, PostLoanService.overdueDays(null));
    }

    @Test
    void createOverdue_over90Days_generatesCriticalWarning() {
        customerExists();
        when(overdueMapper.insert(any(OverdueRecord.class))).thenAnswer(inv -> {
            OverdueRecord record = inv.getArgument(0);
            record.setOverdueId(9L);
            when(overdueMapper.selectById(9L)).thenReturn(record);
            return 1;
        });
        when(riskWarningMapper.selectByCustomerId("C1")).thenReturn(List.of());

        OverdueRecord record = new OverdueRecord();
        record.setCustomerId("C1");
        record.setOverduePrincipal(new BigDecimal("800000"));
        record.setOverdueStartDate(LocalDate.now().minusDays(120));
        record.setLoanNo("LN-001");

        service.createOverdue(record);

        verify(riskWarningMapper).insert(argThat((RiskWarning w) ->
            "AUTO_OVERDUE_9".equals(w.getWarningCode())
                && "CRITICAL".equals(w.getRiskLevel())
                && "C1".equals(w.getCustomerId())));
    }

    @Test
    void addCollection_full_payoffClosesOverdue() {
        OverdueRecord overdue = new OverdueRecord();
        overdue.setOverdueId(5L);
        overdue.setCustomerId("C1");
        overdue.setOverduePrincipal(new BigDecimal("10000"));
        overdue.setOverdueInterest(new BigDecimal("500"));
        overdue.setRecoveredAmount(new BigDecimal("10500"));
        overdue.setStatus("OPEN");
        when(overdueMapper.selectById(5L)).thenReturn(overdue);

        CollectionRecord collection = new CollectionRecord();
        collection.setResult("FULL");
        collection.setCollectionMethod("LEGAL");
        collection.setCollector("张三");

        service.addCollection(5L, collection);

        verify(overdueMapper).updateById(argThat(o ->
            "CLOSED".equals(o.getStatus()) && "RECOVERED".equals(o.getCollectionStatus())));
    }

    @Test
    void approveReview_belowUsedQuota_rejected() {
        QuotaAnnualReview review = new QuotaAnnualReview();
        review.setReviewId(1L);
        review.setQuotaId(100L);
        review.setStatus("SUBMITTED");
        review.setProposedQuota(new BigDecimal("500000"));
        when(reviewMapper.selectById(1L)).thenReturn(review);

        CreditQuota quota = new CreditQuota();
        quota.setQuotaId(100L);
        quota.setUsedQuota(new BigDecimal("600000"));
        when(creditQuotaMapper.selectById(100L)).thenReturn(quota);

        QuotaAnnualReview payload = new QuotaAnnualReview();
        payload.setApprovedQuota(new BigDecimal("500000"));

        assertThrows(BusinessException.class, () -> service.approveReview(1L, payload));
        verify(creditQuotaMapper, never()).updateById(any());
    }

    @Test
    void approveReview_valid_updatesQuotaAndStatus() {
        QuotaAnnualReview review = new QuotaAnnualReview();
        review.setReviewId(2L);
        review.setQuotaId(101L);
        review.setStatus("SUBMITTED");
        when(reviewMapper.selectById(2L)).thenReturn(review);
        when(customerInfoMapper.selectAll()).thenReturn(List.of());

        CreditQuota quota = new CreditQuota();
        quota.setQuotaId(101L);
        quota.setUsedQuota(new BigDecimal("100000"));
        when(creditQuotaMapper.selectById(101L)).thenReturn(quota);

        QuotaAnnualReview payload = new QuotaAnnualReview();
        payload.setApprovedQuota(new BigDecimal("900000"));
        payload.setApproveOpinion("同意");

        service.approveReview(2L, payload);

        verify(creditQuotaMapper).updateById(argThat(q ->
            q.getQuotaId().equals(101L) && q.getTotalQuota().compareTo(new BigDecimal("900000")) == 0));
        verify(reviewMapper).updateById(argThat(r -> "APPROVED".equals(r.getStatus())));
    }

    @Test
    void collateralEnrichment_computesAvailableAndCoverage() {
        customerExists();
        when(collateralMapper.selectById(3L)).thenReturn(collateral());
        GuaranteeCollateral result = service.getCollateral(3L);
        assertEquals(0, new BigDecimal("700000.00").compareTo(result.getAvailableGuaranteeAmount()));
        assertEquals(0, new BigDecimal("50.00").compareTo(result.getCoverageRate()));
    }

    private GuaranteeCollateral collateral() {
        GuaranteeCollateral item = new GuaranteeCollateral();
        item.setCollateralId(3L);
        item.setCustomerId("C1");
        item.setAppraisedValue(new BigDecimal("1000000"));
        item.setMortgageRate(new BigDecimal("70"));
        item.setGuaranteedAmount(new BigDecimal("500000"));
        return item;
    }
}
