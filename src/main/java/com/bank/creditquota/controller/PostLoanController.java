package com.bank.creditquota.controller;

import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.entity.CollectionRecord;
import com.bank.creditquota.entity.GuaranteeCollateral;
import com.bank.creditquota.entity.LoanClassification;
import com.bank.creditquota.entity.OverdueRecord;
import com.bank.creditquota.entity.PostLoanInspection;
import com.bank.creditquota.entity.QuotaAnnualReview;
import com.bank.creditquota.service.PostLoanService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 贷后管理接口：押品台账、贷后检查、五级分类、逾期催收、额度年审。
 */
@RestController
@RequestMapping("/api/v1/postloan")
public class PostLoanController {

    private final PostLoanService postLoanService;

    public PostLoanController(PostLoanService postLoanService) {
        this.postLoanService = postLoanService;
    }

    /** 贷后总览：押品覆盖、检查进度、五级分类、逾期与年审待办 */
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary() {
        return ResponseEntity.ok(postLoanService.summary());
    }

    // ==================== 押品/担保 ====================

    @GetMapping("/collaterals")
    public ResponseEntity<PageResult<GuaranteeCollateral>> collaterals(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String collateralType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ResponseEntity.ok(postLoanService.pageCollaterals(page, pageSize, customerId,
            collateralType, status, keyword));
    }

    @GetMapping("/collaterals/{collateralId}")
    public ResponseEntity<GuaranteeCollateral> collateral(@PathVariable Long collateralId) {
        return ResponseEntity.ok(postLoanService.getCollateral(collateralId));
    }

    @PostMapping("/collaterals")
    public ResponseEntity<GuaranteeCollateral> createCollateral(@RequestBody GuaranteeCollateral record,
                                                                HttpServletRequest request) {
        record.setCreatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.createCollateral(record));
    }

    @PutMapping("/collaterals/{collateralId}")
    public ResponseEntity<GuaranteeCollateral> updateCollateral(@PathVariable Long collateralId,
                                                                @RequestBody GuaranteeCollateral record,
                                                                HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.updateCollateral(collateralId, record));
    }

    @DeleteMapping("/collaterals/{collateralId}")
    public ResponseEntity<Void> deleteCollateral(@PathVariable Long collateralId) {
        postLoanService.deleteCollateral(collateralId);
        return ResponseEntity.noContent().build();
    }

    // ==================== 贷后检查 ====================

    @GetMapping("/inspections")
    public ResponseEntity<PageResult<PostLoanInspection>> inspections(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String inspectionType,
            @RequestParam(required = false) String keyword) {
        return ResponseEntity.ok(postLoanService.pageInspections(page, pageSize, customerId,
            status, inspectionType, keyword));
    }

    @GetMapping("/inspections/{inspectionId}")
    public ResponseEntity<PostLoanInspection> inspection(@PathVariable Long inspectionId) {
        return ResponseEntity.ok(postLoanService.getInspection(inspectionId));
    }

    @PostMapping("/inspections")
    public ResponseEntity<PostLoanInspection> createInspection(@RequestBody PostLoanInspection record,
                                                               HttpServletRequest request) {
        record.setCreatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.createInspection(record));
    }

    @PutMapping("/inspections/{inspectionId}")
    public ResponseEntity<PostLoanInspection> updateInspection(@PathVariable Long inspectionId,
                                                               @RequestBody PostLoanInspection record,
                                                               HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.updateInspection(inspectionId, record));
    }

    /** 提交检查结果，结论或风险信号触发自动预警 */
    @PutMapping("/inspections/{inspectionId}/complete")
    public ResponseEntity<PostLoanInspection> completeInspection(@PathVariable Long inspectionId,
                                                                 @RequestBody PostLoanInspection record,
                                                                 HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.completeInspection(inspectionId, record));
    }

    @DeleteMapping("/inspections/{inspectionId}")
    public ResponseEntity<Void> deleteInspection(@PathVariable Long inspectionId) {
        postLoanService.deleteInspection(inspectionId);
        return ResponseEntity.noContent().build();
    }

    // ==================== 五级分类 ====================

    @GetMapping("/classifications")
    public ResponseEntity<PageResult<LoanClassification>> classifications(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String fiveLevel,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ResponseEntity.ok(postLoanService.pageClassifications(page, pageSize, customerId,
            fiveLevel, status, keyword));
    }

    @GetMapping("/classifications/{classificationId}")
    public ResponseEntity<LoanClassification> classification(@PathVariable Long classificationId) {
        return ResponseEntity.ok(postLoanService.getClassification(classificationId));
    }

    @PostMapping("/classifications")
    public ResponseEntity<LoanClassification> createClassification(@RequestBody LoanClassification record,
                                                                   HttpServletRequest request) {
        record.setCreatedBy(currentUser(request));
        if (record.getClassifier() == null) {
            record.setClassifier(currentUser(request));
        }
        return ResponseEntity.ok(postLoanService.createClassification(record));
    }

    @PutMapping("/classifications/{classificationId}")
    public ResponseEntity<LoanClassification> updateClassification(@PathVariable Long classificationId,
                                                                   @RequestBody LoanClassification record,
                                                                   HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.updateClassification(classificationId, record));
    }

    @PutMapping("/classifications/{classificationId}/confirm")
    public ResponseEntity<LoanClassification> confirmClassification(@PathVariable Long classificationId,
                                                                    HttpServletRequest request) {
        return ResponseEntity.ok(postLoanService.confirmClassification(classificationId, currentUser(request)));
    }

    @DeleteMapping("/classifications/{classificationId}")
    public ResponseEntity<Void> deleteClassification(@PathVariable Long classificationId) {
        postLoanService.deleteClassification(classificationId);
        return ResponseEntity.noContent().build();
    }

    // ==================== 逾期催收 ====================

    @GetMapping("/overdues")
    public ResponseEntity<PageResult<OverdueRecord>> overdues(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String collectionStatus,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        return ResponseEntity.ok(postLoanService.pageOverdues(page, pageSize, customerId,
            collectionStatus, status, keyword));
    }

    @GetMapping("/overdues/{overdueId}")
    public ResponseEntity<OverdueRecord> overdue(@PathVariable Long overdueId) {
        return ResponseEntity.ok(postLoanService.getOverdue(overdueId));
    }

    @PostMapping("/overdues")
    public ResponseEntity<OverdueRecord> createOverdue(@RequestBody OverdueRecord record,
                                                       HttpServletRequest request) {
        record.setCreatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.createOverdue(record));
    }

    @PutMapping("/overdues/{overdueId}")
    public ResponseEntity<OverdueRecord> updateOverdue(@PathVariable Long overdueId,
                                                       @RequestBody OverdueRecord record,
                                                       HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.updateOverdue(overdueId, record));
    }

    @DeleteMapping("/overdues/{overdueId}")
    public ResponseEntity<Void> deleteOverdue(@PathVariable Long overdueId) {
        postLoanService.deleteOverdue(overdueId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/overdues/{overdueId}/collections")
    public ResponseEntity<List<CollectionRecord>> collections(@PathVariable Long overdueId) {
        return ResponseEntity.ok(postLoanService.collections(overdueId));
    }

    /** 新增一次催收动作，并同步更新逾期台账的催收状态 */
    @PostMapping("/overdues/{overdueId}/collections")
    public ResponseEntity<CollectionRecord> addCollection(@PathVariable Long overdueId,
                                                          @RequestBody CollectionRecord record,
                                                          HttpServletRequest request) {
        if (record.getCollector() == null) {
            record.setCollector(currentUser(request));
        }
        return ResponseEntity.ok(postLoanService.addCollection(overdueId, record));
    }

    // ==================== 额度年审 ====================

    @GetMapping("/reviews")
    public ResponseEntity<PageResult<QuotaAnnualReview>> reviews(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer reviewYear,
            @RequestParam(required = false) String keyword) {
        return ResponseEntity.ok(postLoanService.pageReviews(page, pageSize, customerId,
            status, reviewYear, keyword));
    }

    @GetMapping("/reviews/{reviewId}")
    public ResponseEntity<QuotaAnnualReview> review(@PathVariable Long reviewId) {
        return ResponseEntity.ok(postLoanService.getReview(reviewId));
    }

    @PostMapping("/reviews")
    public ResponseEntity<QuotaAnnualReview> createReview(@RequestBody QuotaAnnualReview record,
                                                          HttpServletRequest request) {
        record.setCreatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.createReview(record));
    }

    @PutMapping("/reviews/{reviewId}")
    public ResponseEntity<QuotaAnnualReview> updateReview(@PathVariable Long reviewId,
                                                          @RequestBody QuotaAnnualReview record,
                                                          HttpServletRequest request) {
        record.setUpdatedBy(currentUser(request));
        return ResponseEntity.ok(postLoanService.updateReview(reviewId, record));
    }

    @PutMapping("/reviews/{reviewId}/submit")
    public ResponseEntity<QuotaAnnualReview> submitReview(@PathVariable Long reviewId) {
        return ResponseEntity.ok(postLoanService.submitReview(reviewId));
    }

    @PutMapping("/reviews/{reviewId}/approve")
    public ResponseEntity<QuotaAnnualReview> approveReview(@PathVariable Long reviewId,
                                                           @RequestBody QuotaAnnualReview record,
                                                           HttpServletRequest request) {
        if (record.getReviewer() == null) {
            record.setReviewer(currentUser(request));
        }
        return ResponseEntity.ok(postLoanService.approveReview(reviewId, record));
    }

    @PutMapping("/reviews/{reviewId}/reject")
    public ResponseEntity<QuotaAnnualReview> rejectReview(@PathVariable Long reviewId,
                                                          @RequestBody QuotaAnnualReview record,
                                                          HttpServletRequest request) {
        if (record.getReviewer() == null) {
            record.setReviewer(currentUser(request));
        }
        return ResponseEntity.ok(postLoanService.rejectReview(reviewId, record));
    }

    @DeleteMapping("/reviews/{reviewId}")
    public ResponseEntity<Void> deleteReview(@PathVariable Long reviewId) {
        postLoanService.deleteReview(reviewId);
        return ResponseEntity.noContent().build();
    }

    private String currentUser(HttpServletRequest request) {
        Object username = request.getAttribute("authUsername");
        return username != null ? String.valueOf(username) : "SYSTEM";
    }
}
