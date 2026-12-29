package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.*;
import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.service.CanonicalTotalService;
import com.bank.creditquota.service.QuotaBalanceCalculator;
import com.bank.creditquota.service.UnifiedCreditService;
import com.bank.creditquota.service.WarningCountService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class UnifiedCreditController {

    @Autowired
    private UnifiedCreditService unifiedCreditService;
    @Autowired(required = false)
    private WarningCountService warningCountService;

    // 客户管理接口
    @PostMapping("/customers")
    public ResponseEntity<CustomerInfo> createCustomer(@RequestBody CustomerInfo customerInfo) {
        customerInfo.setCreatedTime(java.time.LocalDateTime.now());
        CustomerInfo result = unifiedCreditService.createCustomer(customerInfo);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/customers/{customerId}")
    public ResponseEntity<CustomerInfo> updateCustomer(
            @PathVariable String customerId,
            @RequestBody CustomerInfo customerInfo) {
        customerInfo.setCustomerId(customerId);
        customerInfo.setUpdatedTime(java.time.LocalDateTime.now());
        CustomerInfo result = unifiedCreditService.updateCustomer(customerInfo);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}")
    public ResponseEntity<CustomerInfo> getCustomer(@PathVariable String customerId) {
        CustomerInfo customerInfo = unifiedCreditService.getCustomerById(customerId);
        if (customerInfo != null) {
            return ResponseEntity.ok(customerInfo);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers")
    public ResponseEntity<Object> getCustomers(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String customerType,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        if (page != null) {
            return ResponseEntity.ok(unifiedCreditService.pageCustomers(page, size != null ? size : 10, keyword, customerType, status));
        }
        List<CustomerInfo> customerList = unifiedCreditService.getAllCustomers(pageNum, pageSize);
        return ResponseEntity.ok(customerList);
    }

    // 集团关系管理接口
    @PostMapping("/customers/{customerId}/groups")
    public ResponseEntity<GroupRelationship> createGroupRelationship(
            @PathVariable String customerId,
            @RequestBody GroupRelationship groupRelationship) {
        groupRelationship.setParentCustomerId(customerId);
        groupRelationship.setCreatedTime(java.time.LocalDateTime.now());
        GroupRelationship result = unifiedCreditService.createGroupRelationship(groupRelationship);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/group-relationships/{relationshipId}")
    public ResponseEntity<GroupRelationship> updateGroupRelationship(
            @PathVariable Long relationshipId,
            @RequestBody GroupRelationship groupRelationship) {
        groupRelationship.setUpdatedTime(java.time.LocalDateTime.now());
        GroupRelationship result = unifiedCreditService.updateGroupRelationship(groupRelationship);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/children")
    public ResponseEntity<List<GroupRelationship>> getChildRelationships(@PathVariable String customerId) {
        List<GroupRelationship> relationships = unifiedCreditService.getGroupRelationshipsByParent(customerId);
        return ResponseEntity.ok(relationships);
    }

    @GetMapping("/customers/{customerId}/parents")
    public ResponseEntity<List<GroupRelationship>> getParentRelationships(@PathVariable String customerId) {
        List<GroupRelationship> relationships = unifiedCreditService.getGroupRelationshipsByChild(customerId);
        return ResponseEntity.ok(relationships);
    }

    // 客户关联方管理接口
    @PostMapping("/customers/{customerId}/affiliates")
    public ResponseEntity<CustomerAffiliate> createCustomerAffiliate(
            @PathVariable String customerId,
            @RequestBody CustomerAffiliate customerAffiliate) {
        customerAffiliate.setCustomerId(customerId);
        customerAffiliate.setCreatedTime(java.time.LocalDateTime.now());
        CustomerAffiliate result = unifiedCreditService.createCustomerAffiliate(customerAffiliate);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/customer-affiliates/{affiliateId}")
    public ResponseEntity<CustomerAffiliate> updateCustomerAffiliate(
            @PathVariable Long affiliateId,
            @RequestBody CustomerAffiliate customerAffiliate) {
        customerAffiliate.setUpdatedTime(java.time.LocalDateTime.now());
        CustomerAffiliate result = unifiedCreditService.updateCustomerAffiliate(customerAffiliate);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/affiliates")
    public ResponseEntity<List<CustomerAffiliate>> getCustomerAffiliates(@PathVariable String customerId) {
        List<CustomerAffiliate> affiliates = unifiedCreditService.getCustomerAffiliates(customerId);
        return ResponseEntity.ok(affiliates);
    }

    // 授信申请管理接口
    @PostMapping("/customers/{customerId}/applications")
    public ResponseEntity<CreditApplication> createCreditApplication(
            @PathVariable String customerId,
            @RequestBody CreditApplication creditApplication) {
        creditApplication.setCustomerId(customerId);
        CreditApplication result = unifiedCreditService.createCreditApplication(creditApplication);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/credit-applications/{applicationId}")
    public ResponseEntity<CreditApplication> updateCreditApplication(
            @PathVariable String applicationId,
            @RequestBody CreditApplication creditApplication) {
        creditApplication.setApplicationId(applicationId);
        CreditApplication result = unifiedCreditService.updateCreditApplication(creditApplication);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/credit-applications/{applicationId}")
    public ResponseEntity<CreditApplication> getCreditApplication(@PathVariable String applicationId) {
        CreditApplication application = unifiedCreditService.getCreditApplicationById(applicationId);
        if (application != null) {
            return ResponseEntity.ok(application);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/applications")
    public ResponseEntity<List<CreditApplication>> getCreditApplicationsByCustomer(@PathVariable String customerId) {
        List<CreditApplication> applications = unifiedCreditService.getCreditApplicationsByCustomer(customerId);
        return ResponseEntity.ok(applications);
    }

    // 用信申请管理接口
    @PostMapping("/usage-applications")
    public ResponseEntity<UsageApplication> createUsageApplication(@RequestBody UsageApplication usageApplication) {
        UsageApplication result = unifiedCreditService.createUsageApplication(usageApplication);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/usage-applications/{usageId}")
    public ResponseEntity<UsageApplication> updateUsageApplication(
            @PathVariable String usageId,
            @RequestBody UsageApplication usageApplication) {
        usageApplication.setUsageId(usageId);
        UsageApplication result = unifiedCreditService.updateUsageApplication(usageApplication);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/usage-applications/{usageId}")
    public ResponseEntity<UsageApplication> getUsageApplication(@PathVariable String usageId) {
        UsageApplication usageApplication = unifiedCreditService.getUsageApplicationById(usageId);
        if (usageApplication != null) {
            return ResponseEntity.ok(usageApplication);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/usage-applications")
    public ResponseEntity<List<UsageApplication>> getUsageApplicationsByCustomer(@PathVariable String customerId) {
        List<UsageApplication> applications = unifiedCreditService.getUsageApplicationsByCustomer(customerId);
        return ResponseEntity.ok(applications);
    }

    // 额度管理接口
    @PostMapping("/customers/{customerId}/quotas")
    public ResponseEntity<CreditQuota> createCreditQuota(
            @PathVariable String customerId,
            @RequestBody CreditQuota creditQuota) {
        creditQuota.setCustomerId(customerId);
        CreditQuota result = unifiedCreditService.createCreditQuota(creditQuota);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/quotas/{quotaId}")
    public ResponseEntity<CreditQuota> updateCreditQuota(
            @PathVariable Long quotaId,
            @RequestBody CreditQuota creditQuota) {
        creditQuota.setQuotaId(quotaId);
        CreditQuota result = unifiedCreditService.updateCreditQuota(creditQuota);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    /** 单源台账汇总（与 /dashboard/summary、/views/layers、/views/groups 同源同过滤） */
    @GetMapping("/quotas/summary")
    public ResponseEntity<java.util.Map<String, Object>> getCreditQuotasSummary() {
        List<CreditQuota> all = unifiedCreditService.getAllCreditQuotas();
        return ResponseEntity.ok(CanonicalTotalService.compute(all, java.time.LocalDate.now()).toSummaryMap());
    }

    @GetMapping("/quotas/{quotaId}")
    public ResponseEntity<CreditQuota> getCreditQuota(@PathVariable Long quotaId) {
        CreditQuota creditQuota = unifiedCreditService.getCreditQuotaById(quotaId);
        if (creditQuota != null) {
            return ResponseEntity.ok(applyCanonicalBalance(creditQuota));
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/quotas/{quotaType}")
    public ResponseEntity<CreditQuota> getCreditQuotaByCustomerAndType(
            @PathVariable String customerId,
            @PathVariable String quotaType) {
        CreditQuota creditQuota = unifiedCreditService.getCreditQuotaByCustomerAndType(customerId, quotaType);
        if (creditQuota != null) {
            return ResponseEntity.ok(applyCanonicalBalance(creditQuota));
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/quotas")
    public ResponseEntity<List<CreditQuota>> getCreditQuotasByCustomer(@PathVariable String customerId) {
        List<CreditQuota> creditQuotas = unifiedCreditService.getCreditQuotasByCustomer(customerId);
        return ResponseEntity.ok(applyCanonicalBalances(creditQuotas));
    }

    @GetMapping("/quotas")
    public ResponseEntity<Object> getAllCreditQuotas(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String quotaType,
            @RequestParam(required = false) String quotaStatus) {
        if (page != null) {
            PageResult<CreditQuota> pageResult = unifiedCreditService.pageQuotas(
                    page, size != null ? size : 10, customerId, quotaType, quotaStatus);
            if (pageResult != null && !(pageResult instanceof com.bank.creditquota.dto.QuotaPage)) {
                pageResult.setList(applyCanonicalBalances(pageResult.getList()));
            }
            return ResponseEntity.ok(pageResult);
        }
        List<CreditQuota> all = unifiedCreditService.getAllCreditQuotas();
        var scope = CanonicalTotalService.scope(all, java.time.LocalDate.now());
        return ResponseEntity.ok(all.stream().map(scope::detail).toList());
    }

    private CreditQuota applyCanonicalBalance(CreditQuota quota) {
        return QuotaBalanceCalculator.forDisplay(quota, java.time.LocalDate.now());
    }

    private List<CreditQuota> applyCanonicalBalances(List<CreditQuota> quotas) {
        return quotas == null ? null : quotas.stream().map(this::applyCanonicalBalance).toList();
    }

    // 额度使用明细接口
    @PostMapping("/quotas/{quotaId}/usage-details")
    public ResponseEntity<QuotaUsageDetail> createQuotaUsageDetail(
            @PathVariable Long quotaId,
            @RequestBody QuotaUsageDetail quotaUsageDetail) {
        quotaUsageDetail.setQuotaId(quotaId);
        QuotaUsageDetail result = unifiedCreditService.createQuotaUsageDetail(quotaUsageDetail);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/quotas/{quotaId}/usage-details")
    public ResponseEntity<List<QuotaUsageDetail>> getQuotaUsageDetailsByQuotaId(@PathVariable Long quotaId) {
        List<QuotaUsageDetail> details = unifiedCreditService.getQuotaUsageDetailsByQuotaId(quotaId);
        return ResponseEntity.ok(details);
    }

    // 额度管控接口
    @PostMapping("/quotas/{quotaId}/occupy")
    public ResponseEntity<QuotaResponseDTO> occupyQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.occupyQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/release")
    public ResponseEntity<QuotaResponseDTO> releaseQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.releaseQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/pre-occupy")
    public ResponseEntity<QuotaResponseDTO> preOccupyQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.preOccupyQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/cancel-pre-occupy")
    public ResponseEntity<QuotaResponseDTO> cancelPreOccupiedQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.cancelPreOccupiedQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/freeze")
    public ResponseEntity<QuotaResponseDTO> freezeQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.freezeQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/unfreeze")
    public ResponseEntity<QuotaResponseDTO> unfreezeQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.unfreezeQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/enable")
    public ResponseEntity<QuotaResponseDTO> enableQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.enableQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/disable")
    public ResponseEntity<QuotaResponseDTO> disableQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.disableQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/adjust")
    public ResponseEntity<QuotaResponseDTO> adjustQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.adjustQuota(request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/quotas/{quotaId}/distribute")
    public ResponseEntity<QuotaResponseDTO> distributeGroupQuota(
            @PathVariable Long quotaId,
            @RequestBody QuotaRequestDTO request) {
        request.setQuotaId(quotaId);
        QuotaResponseDTO response = unifiedCreditService.distributeGroupQuota(request);
        return ResponseEntity.ok(response);
    }

    // 额度查询接口
    @GetMapping("/customers/{customerId}/quota-summary")
    public ResponseEntity<QuotaResponseDTO> getCustomerTotalQuota(@PathVariable String customerId) {
        QuotaResponseDTO response = unifiedCreditService.getTotalQuotaInfo(customerId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/groups/{groupId}/quota-summary")
    public ResponseEntity<QuotaResponseDTO> getGroupTotalQuota(@PathVariable String groupId) {
        QuotaResponseDTO response = unifiedCreditService.getGroupTotalQuotaInfo(groupId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/groups/{groupId}/member-quotas")
    public ResponseEntity<QuotaResponseDTO> getGroupMembersQuota(@PathVariable String groupId) {
        QuotaResponseDTO response = unifiedCreditService.getGroupMemberQuotas(groupId);
        return ResponseEntity.ok(response);
    }

    // 风险监控接口
    @PostMapping("/customers/{customerId}/risk-indexes")
    public ResponseEntity<RiskMonitoringIndex> createRiskMonitoringIndex(
            @PathVariable String customerId,
            @RequestBody RiskMonitoringIndex riskMonitoringIndex) {
        riskMonitoringIndex.setCustomerId(customerId);
        RiskMonitoringIndex result = unifiedCreditService.createRiskMonitoringIndex(riskMonitoringIndex);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/risk-indexes/{indexId}")
    public ResponseEntity<RiskMonitoringIndex> updateRiskMonitoringIndex(
            @PathVariable Long indexId,
            @RequestBody RiskMonitoringIndex riskMonitoringIndex) {
        RiskMonitoringIndex result = unifiedCreditService.updateRiskMonitoringIndex(riskMonitoringIndex);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/risk-indexes")
    public ResponseEntity<List<RiskMonitoringIndex>> getRiskMonitoringIndicesByCustomerId(@PathVariable String customerId) {
        List<RiskMonitoringIndex> indices = unifiedCreditService.getRiskMonitoringIndexesByCustomer(customerId);
        return ResponseEntity.ok(indices);
    }

    @GetMapping("/customers/{customerId}/risk-check")
    public ResponseEntity<List<RiskMonitoringIndex>> checkCustomerRiskIndices(@PathVariable String customerId) {
        List<RiskMonitoringIndex> result = unifiedCreditService.checkRiskIndexesByCustomer(customerId);
        return ResponseEntity.ok(result);
    }

    // 风险预警接口
    @PostMapping("/customers/{customerId}/risk-warnings")
    public ResponseEntity<RiskWarning> createRiskWarning(
            @PathVariable String customerId,
            @RequestBody RiskWarning riskWarning) {
        riskWarning.setCustomerId(customerId);
        RiskWarning result = unifiedCreditService.createRiskWarning(riskWarning);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/risk-warnings/{warningId}")
    public ResponseEntity<RiskWarning> updateRiskWarning(
            @PathVariable Long warningId,
            @RequestBody RiskWarning riskWarning) {
        RiskWarning result = unifiedCreditService.updateRiskWarning(riskWarning);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/customers/{customerId}/risk-warnings")
    public ResponseEntity<List<RiskWarning>> getRiskWarningsByCustomerId(@PathVariable String customerId) {
        List<RiskWarning> warnings = unifiedCreditService.getRiskWarningsByCustomer(customerId);
        return ResponseEntity.ok(warnings);
    }

    @GetMapping("/risk-indexes")
    public ResponseEntity<List<RiskMonitoringIndex>> getAllRiskIndexes() {
        return ResponseEntity.ok(unifiedCreditService.getAllRiskMonitoringIndexes());
    }

    /** 单源预警汇总与预占超时聚合（与工作台、待办、AI facts 同源同数） */
    @GetMapping("/risk-warnings/summary")
    public ResponseEntity<java.util.Map<String, Object>> getRiskWarningsSummary(
            @RequestParam(required = false) String customerId) {
        if (warningCountService != null) {
            return ResponseEntity.ok(warningCountService.summary(customerId));
        }
        List<RiskWarning> all = (customerId != null && !customerId.isBlank())
                ? unifiedCreditService.getRiskWarningsByCustomer(customerId.trim())
                : unifiedCreditService.getAllRiskWarnings();
        long active = all != null ? all.stream().filter(WarningCountService::isActiveWarning).count() : 0L;
        java.util.Map<String, Object> fallback = new java.util.LinkedHashMap<>();
        fallback.put("caliberNote", WarningCountService.ACTIVE_CALIBER_NOTE);
        fallback.put("total", all != null ? all.size() : 0L);
        fallback.put("activeCount", active);
        fallback.put("holdTimeoutCount", 0);
        fallback.put("holdTimeoutAlerts", java.util.Collections.emptyList());
        return ResponseEntity.ok(fallback);
    }

    @GetMapping("/risk-warnings")
    public ResponseEntity<Object> getAllRiskWarnings(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String customerId) {
        if (page != null) {
            return ResponseEntity.ok(unifiedCreditService.pageRiskWarnings(page, size != null ? size : 10, status, riskLevel, customerId));
        }
        return ResponseEntity.ok(unifiedCreditService.getAllRiskWarnings());
    }

    @PutMapping("/risk-warnings/{warningId}/handle")
    public ResponseEntity<?> handleRiskWarning(
            @PathVariable Long warningId,
            @RequestParam(required = false) String expectedStatus,
            @RequestAttribute(value = "authUsername", required = false) String operator,
            @RequestBody RiskWarning riskWarning) {
        // 预警中心只提交用户看到的待处理/处理中记录。旧风险页未带前置状态，保留其原契约。
        if (expectedStatus != null) {
            if (operator == null || operator.isBlank()) {
                return ResponseEntity.status(403).body(ApiResponse.error(403, "无法确认当前处理人"));
            }
            String target = riskWarning.getWarningStatus();
            boolean claim = "UNHANDLED".equals(expectedStatus) && "HANDLING".equals(target);
            boolean finish = "HANDLING".equals(expectedStatus) && "HANDLED".equals(target);
            String result = riskWarning.getHandleResult();
            if (!claim && (!finish || result == null || result.isBlank())) {
                return ResponseEntity.badRequest().body(ApiResponse.error(400, "请检查预警状态与处理结果"));
            }
            RiskWarning updated = unifiedCreditService.transitionRiskWarning(
                    warningId, expectedStatus, target, operator, claim ? null : result.trim());
            if (updated == null) {
                return ResponseEntity.status(409).body(ApiResponse.error(409, "预警状态已变化，请重新核对"));
            }
            return ResponseEntity.ok(ApiResponse.ok(updated));
        }
        RiskWarning result = unifiedCreditService.handleRiskWarning(warningId, riskWarning);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    // 审批流程接口
    @GetMapping("/approval-processes")
    public ResponseEntity<Object> getAllApprovalProcesses(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String businessType) {
        if (page != null) {
            return ResponseEntity.ok(unifiedCreditService.pageApprovalProcesses(page, size != null ? size : 10, status, businessType));
        }
        return ResponseEntity.ok(unifiedCreditService.getAllApprovalProcesses());
    }

    @PostMapping("/approval-processes")
    public ResponseEntity<ApprovalProcess> createApprovalProcess(@RequestBody ApprovalProcess approvalProcess) {
        ApprovalProcess result = unifiedCreditService.createApprovalProcess(approvalProcess);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.badRequest().build();
        }
    }

    @PutMapping("/approval-processes/{processId}")
    public ResponseEntity<ApprovalProcess> updateApprovalProcess(
            @PathVariable String processId,
            @RequestBody ApprovalProcess approvalProcess) {
        approvalProcess.setProcessId(processId);
        ApprovalProcess result = unifiedCreditService.updateApprovalProcess(approvalProcess);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/approval-processes/{processId}")
    public ResponseEntity<ApprovalProcess> getApprovalProcess(@PathVariable String processId) {
        ApprovalProcess process = unifiedCreditService.getApprovalProcessById(processId);
        if (process != null) {
            return ResponseEntity.ok(process);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @PutMapping("/approval-nodes/{nodeId}/complete")
    public ResponseEntity<ApprovalNode> completeApprovalNode(
            @PathVariable Long nodeId,
            @RequestBody ApprovalNode approvalNode) {
        approvalNode.setNodeId(nodeId);
        ApprovalNode result = unifiedCreditService.completeApprovalNode(nodeId, approvalNode);
        if (result != null) {
            return ResponseEntity.ok(result);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/approval-processes/{processId}/nodes")
    public ResponseEntity<List<ApprovalNode>> getApprovalNodesByProcessId(@PathVariable String processId) {
        List<ApprovalNode> nodes = unifiedCreditService.getApprovalNodesByProcess(processId);
        return ResponseEntity.ok(nodes);
    }

    // ==================== 新增接口 ====================

    /** 额度充足性检查（详细版，返回失败原因与额度快照） */
    @PostMapping("/quotas/check")
    public ResponseEntity<QuotaResponseDTO> checkQuota(@RequestBody QuotaRequestDTO request) {
        return ResponseEntity.ok(unifiedCreditService.checkQuotaDetailed(request));
    }

    /** 删除客户（存在额度/申请时返回 400 与原因） */
    @DeleteMapping("/customers/{customerId}")
    public ResponseEntity<com.bank.creditquota.common.ApiResponse<Void>> deleteCustomer(@PathVariable String customerId) {
        unifiedCreditService.deleteCustomer(customerId);
        return ResponseEntity.ok(com.bank.creditquota.common.ApiResponse.ok(null));
    }

    /** 删除额度（存在占用/冻结时返回 400 与原因） */
    @DeleteMapping("/quotas/{quotaId}")
    public ResponseEntity<com.bank.creditquota.common.ApiResponse<Void>> deleteQuota(@PathVariable Long quotaId) {
        unifiedCreditService.deleteQuota(quotaId);
        return ResponseEntity.ok(com.bank.creditquota.common.ApiResponse.ok(null));
    }

    /** 获取额度多层管控层级视图（祖先链 + 子额度树） */
    @GetMapping("/quotas/{quotaId}/hierarchy")
    public ResponseEntity<com.bank.creditquota.dto.QuotaHierarchyDTO> getQuotaHierarchy(@PathVariable Long quotaId) {
        com.bank.creditquota.dto.QuotaHierarchyDTO hierarchy = unifiedCreditService.getQuotaHierarchy(quotaId);
        if (hierarchy != null) {
            return ResponseEntity.ok(hierarchy);
        }
        return ResponseEntity.notFound().build();
    }

    /** 获取客户名下全部额度的多层管控树 */
    @GetMapping("/customers/{customerId}/quota-hierarchy")
    public ResponseEntity<List<com.bank.creditquota.dto.QuotaHierarchyNodeDTO>> getCustomerQuotaHierarchy(
            @PathVariable String customerId) {
        return ResponseEntity.ok(unifiedCreditService.getCustomerQuotaHierarchy(customerId));
    }

    /** 批量风险检查：全部客户指标超阈值自动生成预警 */
    @PostMapping("/risk-check/batch")
    public ResponseEntity<List<RiskMonitoringIndex>> checkAllRiskIndexes() {
        return ResponseEntity.ok(unifiedCreditService.checkAllRiskIndexes());
    }
}
