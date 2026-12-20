package com.bank.creditquota.service.impl;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.GroupMemberQuotaDTO;
import com.bank.creditquota.dto.QuotaHierarchyDTO;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.dto.QuotaHierarchyNodeDTO;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.*;
import com.bank.creditquota.enums.DataRealm;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.QuotaOpMode;
import com.bank.creditquota.mapper.*;
import com.bank.creditquota.service.LedgerSupport;
import com.bank.creditquota.service.LockBucketService;
import com.bank.creditquota.service.ProductQuotaConfigService;
import com.bank.creditquota.service.QuotaResolver;
import com.bank.creditquota.service.UnifiedCreditService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class UnifiedCreditServiceImpl implements UnifiedCreditService {

    private static final Logger log = LoggerFactory.getLogger(UnifiedCreditServiceImpl.class);

    @Autowired
    private CustomerInfoMapper customerInfoMapper;

    @Autowired
    private GroupRelationshipMapper groupRelationshipMapper;

    @Autowired
    private CreditQuotaMapper creditQuotaMapper;

    @Autowired
    private CreditApplicationMapper creditApplicationMapper;

    @Autowired
    private QuotaUsageDetailMapper quotaUsageDetailMapper;

    @Autowired
    private RiskMonitoringIndexMapper riskMonitoringIndexMapper;

    @Autowired
    private RiskWarningMapper riskWarningMapper;

    @Autowired
    private ApprovalProcessMapper approvalProcessMapper;

    @Autowired
    private ApprovalNodeMapper approvalNodeMapper;

    @Autowired
    private UsageApplicationMapper usageApplicationMapper;

    @Autowired
    private CustomerAffiliateMapper customerAffiliateMapper;

    @Autowired(required = false)
    private SysParamConfigMapper sysParamConfigMapper;

    @Autowired(required = false)
    private ProductQuotaConfigService productQuotaConfigService;

    @Autowired
    private RedissonClient redissonClient;

    @Autowired(required = false)
    private TransactionTemplate transactionTemplate;

    @Autowired(required = false)
    private CreditLedgerTxnMapper creditLedgerTxnMapper;

    @Autowired(required = false)
    private CreditOccupancyMapper creditOccupancyMapper;

    @Autowired(required = false)
    private CreditNodeLockMapper creditNodeLockMapper;

    @Autowired(required = false)
    private LockBucketService lockBucketService;

    @Autowired(required = false)
    private QuotaResolver quotaResolver;

    @Value("${uqms.sim.enabled:false}")
    private boolean simEnabled = false;

    // 客户信息管理
    @Override
    public CustomerInfo createCustomer(CustomerInfo customerInfo) {
        try {
            customerInfo.setCreatedTime(LocalDateTime.now());
            customerInfoMapper.insert(customerInfo);
            return customerInfo;
        } catch (Exception e) {
            log.error("Failed to create customer", e);
            return null;
        }
    }

    @Override
    public CustomerInfo updateCustomer(CustomerInfo customerInfo) {
        try {
            customerInfo.setUpdatedTime(LocalDateTime.now());
            customerInfoMapper.updateById(customerInfo);
            return customerInfo;
        } catch (Exception e) {
            log.error("Failed to update customer", e);
            return null;
        }
    }

    @Override
    public CustomerInfo getCustomerById(String customerId) {
        return customerInfoMapper.selectById(customerId);
    }

    @Override
    public List<CustomerInfo> getAllCustomers(int pageNum, int pageSize) {
        // 简化实现，实际应使用分页插件
        return customerInfoMapper.selectAll();
    }

    // 集团客户关系管理
    @Override
    public GroupRelationship createGroupRelationship(GroupRelationship groupRelationship) {
        try {
            groupRelationship.setCreatedTime(LocalDateTime.now());
            groupRelationshipMapper.insert(groupRelationship);
            return groupRelationship;
        } catch (Exception e) {
            log.error("Failed to create group relationship", e);
            return null;
        }
    }

    @Override
    public GroupRelationship updateGroupRelationship(GroupRelationship groupRelationship) {
        try {
            groupRelationship.setUpdatedTime(LocalDateTime.now());
            groupRelationshipMapper.updateById(groupRelationship);
            return groupRelationship;
        } catch (Exception e) {
            log.error("Failed to update group relationship", e);
            return null;
        }
    }

    @Override
    public List<GroupRelationship> getGroupRelationshipsByParent(String parentCustomerId) {
        return groupRelationshipMapper.selectByParentCustomerId(parentCustomerId);
    }

    @Override
    public List<GroupRelationship> getGroupRelationshipsByChild(String childCustomerId) {
        return groupRelationshipMapper.selectByChildCustomerId(childCustomerId);
    }

    // 客户关联方管理
    @Override
    public CustomerAffiliate createCustomerAffiliate(CustomerAffiliate customerAffiliate) {
        try {
            customerAffiliate.setCreatedTime(LocalDateTime.now());
            customerAffiliateMapper.insert(customerAffiliate);
            return customerAffiliate;
        } catch (Exception e) {
            log.error("Failed to create customer affiliate", e);
            return null;
        }
    }

    @Override
    public CustomerAffiliate updateCustomerAffiliate(CustomerAffiliate customerAffiliate) {
        try {
            customerAffiliate.setUpdatedTime(LocalDateTime.now());
            customerAffiliateMapper.updateById(customerAffiliate);
            return customerAffiliate;
        } catch (Exception e) {
            log.error("Failed to update customer affiliate", e);
            return null;
        }
    }

    @Override
    public List<CustomerAffiliate> getCustomerAffiliates(String customerId) {
        return customerAffiliateMapper.selectByCustomerId(customerId);
    }

    // 授信申请管理
    @Override
    public CreditApplication createCreditApplication(CreditApplication creditApplication) {
        try {
            // 仅在调用方未指定申请号时自动生成；演示造数会传入 DEMOAPP_ 前缀的 ID，
            // 供 reset 精确删除，若在此无条件覆盖会导致 DEMO 批复永久残留。
            String applicationId = creditApplication.getApplicationId();
            if (applicationId == null || applicationId.trim().isEmpty()) {
                applicationId = "APP" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
                creditApplication.setApplicationId(applicationId);
            }
            creditApplication.setCreatedTime(LocalDateTime.now());
            creditApplicationMapper.insert(creditApplication);
            return creditApplication;
        } catch (Exception e) {
            log.error("Failed to create credit application", e);
            return null;
        }
    }

    @Override
    public CreditApplication updateCreditApplication(CreditApplication creditApplication) {
        try {
            creditApplication.setUpdatedTime(LocalDateTime.now());
            creditApplicationMapper.updateById(creditApplication);
            return creditApplication;
        } catch (Exception e) {
            log.error("Failed to update credit application", e);
            return null;
        }
    }

    @Override
    public CreditApplication getCreditApplicationById(String applicationId) {
        return creditApplicationMapper.selectById(applicationId);
    }

    @Override
    public List<CreditApplication> getCreditApplicationsByCustomer(String customerId) {
        return creditApplicationMapper.selectByCustomerId(customerId);
    }

    // 用信申请管理
    @Override
    public UsageApplication createUsageApplication(UsageApplication usageApplication) {
        try {
            String usageId = "USA" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            usageApplication.setUsageId(usageId);
            usageApplication.setCreatedTime(LocalDateTime.now());
            usageApplicationMapper.insert(usageApplication);
            return usageApplication;
        } catch (Exception e) {
            log.error("Failed to create usage application", e);
            return null;
        }
    }

    @Override
    public UsageApplication updateUsageApplication(UsageApplication usageApplication) {
        try {
            usageApplication.setUpdatedTime(LocalDateTime.now());
            usageApplicationMapper.updateById(usageApplication);
            return usageApplication;
        } catch (Exception e) {
            log.error("Failed to update usage application", e);
            return null;
        }
    }

    @Override
    public UsageApplication getUsageApplicationById(String usageId) {
        return usageApplicationMapper.selectById(usageId);
    }

    @Override
    public List<UsageApplication> getUsageApplicationsByCustomer(String customerId) {
        return usageApplicationMapper.selectByCustomerId(customerId);
    }

    // 额度管理
    @Override
    public CreditQuota createCreditQuota(CreditQuota creditQuota) {
        try {
            // 设置默认值
            if (creditQuota.getUsedQuota() == null) {
                creditQuota.setUsedQuota(BigDecimal.ZERO);
            }
            if (creditQuota.getFrozenQuota() == null) {
                creditQuota.setFrozenQuota(BigDecimal.ZERO);
            }
            if (creditQuota.getAvailableQuota() == null) {
                creditQuota.setAvailableQuota(creditQuota.getTotalQuota());
            }
            if (creditQuota.getQuotaStatus() == null) {
                creditQuota.setQuotaStatus("ACTIVE");
            }
            if (productQuotaConfigService != null && creditQuota.getQuotaType() != null) {
                ProductQuotaConfigDTO prodCfg = productQuotaConfigService.getByCode(creditQuota.getQuotaType());
                if (prodCfg != null) {
                    if (creditQuota.getQuotaSubtype() == null || creditQuota.getQuotaSubtype().isBlank()) {
                        creditQuota.setQuotaSubtype(prodCfg.getProductName());
                    }
                    if (creditQuota.getExpireDate() == null && creditQuota.getEffectiveDate() != null
                            && prodCfg.getDefaultTermMonths() != null) {
                        creditQuota.setExpireDate(creditQuota.getEffectiveDate().plusMonths(prodCfg.getDefaultTermMonths()));
                    }
                }
            }
            
            creditQuota.setCreatedTime(LocalDateTime.now());
            creditQuotaMapper.insert(creditQuota);
            return creditQuota;
        } catch (Exception e) {
            log.error("Failed to create credit quota", e);
            return null;
        }
    }

    @Override
    public CreditQuota updateCreditQuota(CreditQuota creditQuota) {
        try {
            creditQuota.setUpdatedTime(LocalDateTime.now());
            creditQuotaMapper.updateById(creditQuota);
            return creditQuota;
        } catch (Exception e) {
            log.error("Failed to update credit quota", e);
            return null;
        }
    }

    @Override
    public CreditQuota getCreditQuotaById(Long quotaId) {
        return creditQuotaMapper.selectById(quotaId);
    }

    @Override
    public CreditQuota getCreditQuotaByCustomerAndType(String customerId, String quotaType) {
        return creditQuotaMapper.selectByCustomerIdAndQuotaType(customerId, quotaType);
    }

    @Override
    public List<CreditQuota> getCreditQuotasByCustomer(String customerId) {
        return creditQuotaMapper.selectByCustomerId(customerId);
    }

    // 额度使用明细管理
    @Override
    public QuotaUsageDetail createQuotaUsageDetail(QuotaUsageDetail quotaUsageDetail) {
        try {
            quotaUsageDetail.setCreatedTime(LocalDateTime.now());
            quotaUsageDetailMapper.insert(quotaUsageDetail);
            return quotaUsageDetail;
        } catch (Exception e) {
            log.error("Failed to create quota usage detail", e);
            return null;
        }
    }

    @Override
    public List<QuotaUsageDetail> getQuotaUsageDetailsByQuotaId(Long quotaId) {
        return quotaUsageDetailMapper.selectByQuotaId(quotaId);
    }

    // 统一额度管控
    @Override
    public boolean checkQuota(QuotaRequestDTO request) {
        CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
        if (creditQuota != null) {
            if (!"ACTIVE".equals(creditQuota.getQuotaStatus())) {
                return false;
            }
            if (checkValidity(creditQuota) != null) {
                return false;
            }
            if (creditQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                return false;
            }
            if (creditQuota.getParentQuotaId() != null) {
                String ancestorError = validateAncestors(creditQuota, request.getAmount(), true);
                return ancestorError == null;
            }
            return true;
        }
        return false;
    }

    @Override
    public QuotaResponseDTO occupyQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, true);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_occupy", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota;
            try {
                creditQuota = resolveTargetQuota(request, QuotaOpMode.NEW_OCCUPY);
            } catch (BusinessException be) {
                response.setSuccess(false);
                response.setMessage(be.getMessage());
                return response;
            }
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage(UqmsErrorCode.B002.getCode() + ": 客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);

            // 幂等控制：同一业务参考号已占用过则直接返回首次结果，不重复扣减
            if (request.getReferenceId() != null && !request.getReferenceId().isBlank()) {
                QuotaUsageDetail existing = quotaUsageDetailMapper.selectByBusinessRefNoAndType(
                    request.getReferenceId(), "OCCUPY");
                if (existing != null) {
                    fillQuotaSnapshot(response, creditQuota);
                    response.setSuccess(true);
                    response.setMessage("重复请求，已返回首次占用结果");
                    return response;
                }
            }

            // 锁桶阻断检查
            if (hasActiveBucketLock(creditQuota.getQuotaId())) {
                response.setSuccess(false);
                response.setMessage(UqmsErrorCode.B007.getCode() + ": " + UqmsErrorCode.B007.getMessage());
                return response;
            }

            // 检查额度状态
            if (!"ACTIVE".equals(creditQuota.getQuotaStatus())) {
                response.setSuccess(false);
                response.setMessage("额度未激活");
                return response;
            }

            // 检查有效期
            String validityError = checkValidity(creditQuota);
            if (validityError != null) {
                response.setSuccess(false);
                response.setMessage(validityError);
                return response;
            }

            BigDecimal amount = request.getAmount();
            // 检查可用额度
            if (creditQuota.getAvailableQuota().compareTo(amount) < 0) {
                response.setSuccess(false);
                response.setMessage("额度不足");
                return response;
            }

            // 产品额度配置化规则校验（产品启用状态 & 单笔上限比例）
            String productOccError = validateProductQuotaRule(creditQuota, amount, false);
            if (productOccError != null) {
                response.setSuccess(false);
                response.setMessage(productOccError);
                return response;
            }

            // 多层管控：校验祖先链状态/有效期及共享上限可用额度（锁已在开启事务前按升序获取）
            List<CreditQuota> sharedAncestors = Collections.emptyList();
            if (creditQuota.getParentQuotaId() != null) {
                String ancestorError = validateAncestors(creditQuota, amount, true);
                if (ancestorError != null) {
                    response.setSuccess(false);
                    response.setMessage(ancestorError);
                    return response;
                }
                sharedAncestors = sortByQuotaId(getSharedCeilingAncestorsToCascade(creditQuota));
            }

            // 更新当前额度四元账本与兼容投影
            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = creditQuota.getAvailableQuota();
            BigDecimal newUsedQuota = LedgerSupport.nz(creditQuota.getUsedQuota()).add(amount);
            BigDecimal newAvailableQuota = beforeAvail.subtract(amount);

            creditQuota.setConfirmedNominal(LedgerSupport.nz(creditQuota.getConfirmedNominal()).add(amount));
            creditQuota.setConfirmedExposure(LedgerSupport.nz(creditQuota.getConfirmedExposure()).add(amount));
            creditQuota.setCumulativeDrawnNominal(LedgerSupport.nz(creditQuota.getCumulativeDrawnNominal()).add(amount));
            creditQuota.setCumulativeDrawnExposure(LedgerSupport.nz(creditQuota.getCumulativeDrawnExposure()).add(amount));
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setUsedQuota(newUsedQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.DIRECT_CONFIRM,
                    amount, BigDecimal.ZERO, amount, beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度实占"));

            // 记录兼容明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("OCCUPY");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(amount);
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度占用"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联扣减共享上限祖先额度
            for (CreditQuota ancestor : sharedAncestors) {
                LedgerSupport.ensureLedgerInitialized(ancestor);
                String ancBeforeSnap = LedgerSupport.snapshotJson(ancestor);
                BigDecimal ancBeforeAvail = ancestor.getAvailableQuota();
                BigDecimal ancAfterAvail = ancBeforeAvail.subtract(amount);
                ancestor.setConfirmedNominal(LedgerSupport.nz(ancestor.getConfirmedNominal()).add(amount));
                ancestor.setConfirmedExposure(LedgerSupport.nz(ancestor.getConfirmedExposure()).add(amount));
                ancestor.setCumulativeDrawnNominal(LedgerSupport.nz(ancestor.getCumulativeDrawnNominal()).add(amount));
                ancestor.setCumulativeDrawnExposure(LedgerSupport.nz(ancestor.getCumulativeDrawnExposure()).add(amount));
                LedgerSupport.refreshDerivedFields(ancestor);
                ancestor.setUsedQuota(LedgerSupport.nz(ancestor.getUsedQuota()).add(amount));
                ancestor.setAvailableQuota(ancAfterAvail);
                ancestor.setUpdatedTime(LocalDateTime.now());
                saveQuotaWithVersion(ancestor);
                appendLedgerTxn(ancestor, request, LedgerTxnType.DIRECT_CONFIRM,
                        amount, BigDecimal.ZERO, amount, ancBeforeSnap, LedgerSupport.snapshotJson(ancestor),
                        "下级额度占用联动: 额度#" + creditQuota.getQuotaId());

                QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                ancestorDetail.setQuotaId(ancestor.getQuotaId());
                ancestorDetail.setCustomerId(ancestor.getCustomerId());
                ancestorDetail.setTransactionType("OCCUPY");
                ancestorDetail.setBusinessRefNo(request.getReferenceId());
                ancestorDetail.setTransactionAmount(amount);
                ancestorDetail.setBeforeBalance(ancBeforeAvail);
                ancestorDetail.setAfterBalance(ancAfterAvail);
                ancestorDetail.setBusinessType(resolveBusinessType(request));
                ancestorDetail.setBusinessSystem(resolveBusinessSystem(request));
                ancestorDetail.setOperator(request.getReferenceId());
                ancestorDetail.setRemark("下级额度占用联动: 额度#" + creditQuota.getQuotaId());
                ancestorDetail.setCreatedBy(resolveCreatedBy(request));
                recordQuotaUsageDetail(ancestorDetail);
            }

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度占用成功");
            return response;
        }, "额度占用失败");
    }

    @Override
    public QuotaResponseDTO releaseQuota(QuotaRequestDTO request) {
        return doRepayOrReleaseConfirmed(request, false);
    }

    /**
     * 正常实占还款（TC-09）：
     * - REVOLVING：扣减实占并恢复可用额度；
     * - NON_REVOLVING：扣减实占（未结清余额），但保留 cumulative_drawn_nominal / cumulative_drawn_exposure，严禁恢复可用额度。
     */
    public QuotaResponseDTO repayQuota(QuotaRequestDTO request) {
        return doRepayOrReleaseConfirmed(request, true);
    }

    private QuotaResponseDTO doRepayOrReleaseConfirmed(QuotaRequestDTO request, boolean forceRepay) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, true);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_release", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.RISK_REDUCE);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            BigDecimal amount = request.getAmount();

            BigDecimal newUsedQuota = LedgerSupport.nz(creditQuota.getUsedQuota()).subtract(amount);
            if (newUsedQuota.compareTo(BigDecimal.ZERO) < 0) {
                response.setSuccess(false);
                response.setMessage("释放额度超过已用额度");
                return response;
            }

            boolean nonRevolving = LedgerSupport.isNonRevolving(creditQuota);
            boolean isRepaySemantic = forceRepay || nonRevolving || "REPAY".equalsIgnoreCase(request.getBusinessType());
            LedgerTxnType txnType = isRepaySemantic ? LedgerTxnType.REPAY : LedgerTxnType.RELEASE;

            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = LedgerSupport.nz(creditQuota.getAvailableQuota());

            BigDecimal newConfirmedNom = LedgerSupport.nz(creditQuota.getConfirmedNominal()).subtract(amount);
            if (newConfirmedNom.compareTo(BigDecimal.ZERO) < 0) {
                newConfirmedNom = BigDecimal.ZERO;
            }
            BigDecimal newConfirmedExp = LedgerSupport.nz(creditQuota.getConfirmedExposure()).subtract(amount);
            if (newConfirmedExp.compareTo(BigDecimal.ZERO) < 0) {
                newConfirmedExp = BigDecimal.ZERO;
            }

            creditQuota.setConfirmedNominal(newConfirmedNom);
            creditQuota.setConfirmedExposure(newConfirmedExp);
            creditQuota.setUsedQuota(newUsedQuota);
            // TC-09 核心规则：NON_REVOLVING 还款保留 cumulative_drawn_*，不恢复可用额度
            if (!nonRevolving) {
                BigDecimal newAvail = beforeAvail.add(amount);
                creditQuota.setAvailableQuota(newAvail);
            } else {
                creditQuota.setAvailableQuota(LedgerSupport.computeAvailableNominal(creditQuota));
            }
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, txnType,
                    amount.negate(), BigDecimal.ZERO, amount.negate(),
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, nonRevolving ? "非循环额度还款（不恢复可用额）" : "额度释放"));

            // 记录兼容明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType(isRepaySemantic ? "REPAY" : "RELEASE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(amount);
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(creditQuota.getAvailableQuota());
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, nonRevolving ? "非循环额度还款（不恢复可用额）" : "额度释放"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联释放共享上限祖先额度
            if (creditQuota.getParentQuotaId() != null) {
                for (CreditQuota ancestor : sortByQuotaId(getSharedCeilingAncestorsToCascade(creditQuota))) {
                    BigDecimal releaseAmt = LedgerSupport.nz(ancestor.getUsedQuota()).compareTo(amount) >= 0
                        ? amount : LedgerSupport.nz(ancestor.getUsedQuota());
                    if (releaseAmt.compareTo(BigDecimal.ZERO) > 0) {
                        LedgerSupport.ensureLedgerInitialized(ancestor);
                        String ancBeforeSnap = LedgerSupport.snapshotJson(ancestor);
                        BigDecimal ancBeforeAvail = LedgerSupport.nz(ancestor.getAvailableQuota());
                        boolean ancNonRev = LedgerSupport.isNonRevolving(ancestor);

                        BigDecimal ancNewConfNom = LedgerSupport.nz(ancestor.getConfirmedNominal()).subtract(releaseAmt);
                        if (ancNewConfNom.compareTo(BigDecimal.ZERO) < 0) ancNewConfNom = BigDecimal.ZERO;
                        BigDecimal ancNewConfExp = LedgerSupport.nz(ancestor.getConfirmedExposure()).subtract(releaseAmt);
                        if (ancNewConfExp.compareTo(BigDecimal.ZERO) < 0) ancNewConfExp = BigDecimal.ZERO;

                        ancestor.setConfirmedNominal(ancNewConfNom);
                        ancestor.setConfirmedExposure(ancNewConfExp);
                        ancestor.setUsedQuota(LedgerSupport.nz(ancestor.getUsedQuota()).subtract(releaseAmt));
                        if (!ancNonRev) {
                            ancestor.setAvailableQuota(ancBeforeAvail.add(releaseAmt));
                        } else {
                            ancestor.setAvailableQuota(LedgerSupport.computeAvailableNominal(ancestor));
                        }
                        LedgerSupport.refreshDerivedFields(ancestor);
                        ancestor.setUpdatedTime(LocalDateTime.now());
                        saveQuotaWithVersion(ancestor);
                        appendLedgerTxn(ancestor, request, ancNonRev ? LedgerTxnType.REPAY : LedgerTxnType.RELEASE,
                                releaseAmt.negate(), BigDecimal.ZERO, releaseAmt.negate(),
                                ancBeforeSnap, LedgerSupport.snapshotJson(ancestor),
                                "下级额度释放联动: 额度#" + creditQuota.getQuotaId());

                        QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                        ancestorDetail.setQuotaId(ancestor.getQuotaId());
                        ancestorDetail.setCustomerId(ancestor.getCustomerId());
                        ancestorDetail.setTransactionType("RELEASE");
                        ancestorDetail.setBusinessRefNo(request.getReferenceId());
                        ancestorDetail.setTransactionAmount(releaseAmt);
                        ancestorDetail.setBeforeBalance(ancBeforeAvail);
                        ancestorDetail.setAfterBalance(ancestor.getAvailableQuota());
                        ancestorDetail.setBusinessType(resolveBusinessType(request));
                        ancestorDetail.setBusinessSystem(resolveBusinessSystem(request));
                        ancestorDetail.setOperator(request.getReferenceId());
                        ancestorDetail.setRemark("下级额度释放联动: 额度#" + creditQuota.getQuotaId());
                        ancestorDetail.setCreatedBy(resolveCreatedBy(request));
                        recordQuotaUsageDetail(ancestorDetail);
                    }
                }
            }

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage(nonRevolving ? "非循环额度还款成功（已保留累计提用，不恢复可用额）" : "额度释放成功");
            return response;
        }, "额度释放失败");
    }

    @Override
    public QuotaResponseDTO preOccupyQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, true);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_preoccupy", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota;
            try {
                creditQuota = resolveTargetQuota(request, QuotaOpMode.NEW_OCCUPY);
            } catch (BusinessException be) {
                response.setSuccess(false);
                response.setMessage(be.getMessage());
                return response;
            }
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);

            // 幂等控制：同一业务参考号已预占过则直接返回首次结果
            if (request.getReferenceId() != null && !request.getReferenceId().isBlank()) {
                QuotaUsageDetail existingPre = quotaUsageDetailMapper.selectByBusinessRefNoAndType(
                    request.getReferenceId(), "PRE_OCCUPY");
                if (existingPre != null) {
                    fillQuotaSnapshot(response, creditQuota);
                    response.setSuccess(true);
                    response.setMessage("重复请求，已返回首次预占结果");
                    return response;
                }
            }

            // 锁桶阻断检查
            if (hasActiveBucketLock(creditQuota.getQuotaId())) {
                response.setSuccess(false);
                response.setMessage(UqmsErrorCode.B007.getCode() + ": " + UqmsErrorCode.B007.getMessage());
                return response;
            }

            // 检查额度状态
            if (!"ACTIVE".equals(creditQuota.getQuotaStatus())) {
                response.setSuccess(false);
                response.setMessage("额度未激活");
                return response;
            }

            // 检查有效期
            String preValidityError = checkValidity(creditQuota);
            if (preValidityError != null) {
                response.setSuccess(false);
                response.setMessage(preValidityError);
                return response;
            }

            BigDecimal amount = request.getAmount();
            // 检查可用额度
            if (creditQuota.getAvailableQuota().compareTo(amount) < 0) {
                response.setSuccess(false);
                response.setMessage("额度不足");
                return response;
            }

            // 产品额度配置化规则校验（是否允许预占 & 单笔上限比例）
            String productPreError = validateProductQuotaRule(creditQuota, amount, true);
            if (productPreError != null) {
                response.setSuccess(false);
                response.setMessage(productPreError);
                return response;
            }

            // 多层管控：校验祖先链
            List<CreditQuota> sharedAncestors = Collections.emptyList();
            if (creditQuota.getParentQuotaId() != null) {
                String ancestorError = validateAncestors(creditQuota, amount, true);
                if (ancestorError != null) {
                    response.setSuccess(false);
                    response.setMessage(ancestorError);
                    return response;
                }
                sharedAncestors = sortByQuotaId(getSharedCeilingAncestorsToCascade(creditQuota));
            }

            // 更新额度（仅增加预占与冻结，严禁计入 cumulative_drawn_*）
            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = creditQuota.getAvailableQuota();
            BigDecimal newAvailableQuota = beforeAvail.subtract(amount);
            BigDecimal newFrozenQuota = LedgerSupport.nz(creditQuota.getFrozenQuota()).add(amount);

            creditQuota.setPreOccupiedNominal(LedgerSupport.nz(creditQuota.getPreOccupiedNominal()).add(amount));
            creditQuota.setPreOccupiedExposure(LedgerSupport.nz(creditQuota.getPreOccupiedExposure()).add(amount));
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.PRE_OCCUPY,
                    amount, BigDecimal.ZERO, amount, beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度预占"));

            // 记录兼容明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("PRE_OCCUPY");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(amount);
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度预占"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联预占共享上限祖先额度
            for (CreditQuota ancestor : sharedAncestors) {
                LedgerSupport.ensureLedgerInitialized(ancestor);
                String ancBeforeSnap = LedgerSupport.snapshotJson(ancestor);
                BigDecimal ancBeforeAvail = ancestor.getAvailableQuota();
                BigDecimal ancAfterAvail = ancBeforeAvail.subtract(amount);
                ancestor.setPreOccupiedNominal(LedgerSupport.nz(ancestor.getPreOccupiedNominal()).add(amount));
                ancestor.setPreOccupiedExposure(LedgerSupport.nz(ancestor.getPreOccupiedExposure()).add(amount));
                LedgerSupport.refreshDerivedFields(ancestor);
                ancestor.setAvailableQuota(ancAfterAvail);
                ancestor.setFrozenQuota(LedgerSupport.nz(ancestor.getFrozenQuota()).add(amount));
                ancestor.setUpdatedTime(LocalDateTime.now());
                saveQuotaWithVersion(ancestor);
                appendLedgerTxn(ancestor, request, LedgerTxnType.PRE_OCCUPY,
                        amount, BigDecimal.ZERO, amount, ancBeforeSnap, LedgerSupport.snapshotJson(ancestor),
                        "下级额度预占联动: 额度#" + creditQuota.getQuotaId());

                QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                ancestorDetail.setQuotaId(ancestor.getQuotaId());
                ancestorDetail.setCustomerId(ancestor.getCustomerId());
                ancestorDetail.setTransactionType("PRE_OCCUPY");
                ancestorDetail.setBusinessRefNo(request.getReferenceId());
                ancestorDetail.setTransactionAmount(amount);
                ancestorDetail.setBeforeBalance(ancBeforeAvail);
                ancestorDetail.setAfterBalance(ancAfterAvail);
                ancestorDetail.setBusinessType(resolveBusinessType(request));
                ancestorDetail.setBusinessSystem(resolveBusinessSystem(request));
                ancestorDetail.setOperator(request.getReferenceId());
                ancestorDetail.setRemark("下级额度预占联动: 额度#" + creditQuota.getQuotaId());
                ancestorDetail.setCreatedBy(resolveCreatedBy(request));
                recordQuotaUsageDetail(ancestorDetail);
            }

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度预占成功");
            return response;
        }, "额度预占失败");
    }

    @Override
    public QuotaResponseDTO cancelPreOccupiedQuota(QuotaRequestDTO request) {
        return releasePreOccupiedInternal(request, LedgerTxnType.RELEASE, "CANCEL_PRE_OCCUPY", "取消额度预占");
    }

    /**
     * 预占超时释放（TC-09）：无论是 REVOLVING 还是 NON_REVOLVING，
     * 放款前预占超时释放都必须恢复可用额度，且严禁计入或扣死 cumulative_drawn_*。
     */
    public QuotaResponseDTO expirePreOccupiedQuota(QuotaRequestDTO request) {
        return releasePreOccupiedInternal(request, LedgerTxnType.EXPIRE_RELEASE, "PRE_OCCUPY_EXPIRE", "预占超时自动释放");
    }

    private QuotaResponseDTO releasePreOccupiedInternal(QuotaRequestDTO request,
                                                        LedgerTxnType ledgerTxnType,
                                                        String usageType,
                                                        String defaultRemark) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, true);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_cancel_preoccupy", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.RISK_REDUCE);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            BigDecimal amount = request.getAmount();

            if (LedgerSupport.nz(creditQuota.getFrozenQuota()).compareTo(amount) < 0) {
                response.setSuccess(false);
                response.setMessage("冻结额度不足，无法取消预占");
                return response;
            }

            // TC-09 核心规则：无论 REVOLVING 还是 NON_REVOLVING，放款前预占撤单/超时释放必须恢复可用额度，
            // 且不得计入或扣死 cumulative_drawn_nominal / cumulative_drawn_exposure
            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = LedgerSupport.nz(creditQuota.getAvailableQuota());
            BigDecimal newAvailableQuota = beforeAvail.add(amount);
            BigDecimal newFrozenQuota = LedgerSupport.nz(creditQuota.getFrozenQuota()).subtract(amount);

            BigDecimal newPreNom = LedgerSupport.nz(creditQuota.getPreOccupiedNominal()).subtract(amount);
            if (newPreNom.compareTo(BigDecimal.ZERO) < 0) newPreNom = BigDecimal.ZERO;
            BigDecimal newPreExp = LedgerSupport.nz(creditQuota.getPreOccupiedExposure()).subtract(amount);
            if (newPreExp.compareTo(BigDecimal.ZERO) < 0) newPreExp = BigDecimal.ZERO;

            creditQuota.setPreOccupiedNominal(newPreNom);
            creditQuota.setPreOccupiedExposure(newPreExp);
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, ledgerTxnType,
                    amount.negate(), BigDecimal.ZERO, amount.negate(),
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, defaultRemark));

            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType(usageType);
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(amount);
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, defaultRemark));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联取消共享上限祖先预占
            if (creditQuota.getParentQuotaId() != null) {
                for (CreditQuota ancestor : sortByQuotaId(getSharedCeilingAncestorsToCascade(creditQuota))) {
                    BigDecimal cancelAmt = LedgerSupport.nz(ancestor.getFrozenQuota()).compareTo(amount) >= 0
                        ? amount : LedgerSupport.nz(ancestor.getFrozenQuota());
                    if (cancelAmt.compareTo(BigDecimal.ZERO) > 0) {
                        LedgerSupport.ensureLedgerInitialized(ancestor);
                        String ancBeforeSnap = LedgerSupport.snapshotJson(ancestor);
                        BigDecimal ancBeforeAvail = LedgerSupport.nz(ancestor.getAvailableQuota());
                        BigDecimal ancAfterAvail = ancBeforeAvail.add(cancelAmt);

                        BigDecimal ancNewPreNom = LedgerSupport.nz(ancestor.getPreOccupiedNominal()).subtract(cancelAmt);
                        if (ancNewPreNom.compareTo(BigDecimal.ZERO) < 0) ancNewPreNom = BigDecimal.ZERO;
                        BigDecimal ancNewPreExp = LedgerSupport.nz(ancestor.getPreOccupiedExposure()).subtract(cancelAmt);
                        if (ancNewPreExp.compareTo(BigDecimal.ZERO) < 0) ancNewPreExp = BigDecimal.ZERO;

                        ancestor.setPreOccupiedNominal(ancNewPreNom);
                        ancestor.setPreOccupiedExposure(ancNewPreExp);
                        LedgerSupport.refreshDerivedFields(ancestor);
                        ancestor.setAvailableQuota(ancAfterAvail);
                        ancestor.setFrozenQuota(LedgerSupport.nz(ancestor.getFrozenQuota()).subtract(cancelAmt));
                        ancestor.setUpdatedTime(LocalDateTime.now());
                        saveQuotaWithVersion(ancestor);
                        appendLedgerTxn(ancestor, request, ledgerTxnType,
                                cancelAmt.negate(), BigDecimal.ZERO, cancelAmt.negate(),
                                ancBeforeSnap, LedgerSupport.snapshotJson(ancestor),
                                "下级取消预占联动: 额度#" + creditQuota.getQuotaId());

                        QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                        ancestorDetail.setQuotaId(ancestor.getQuotaId());
                        ancestorDetail.setCustomerId(ancestor.getCustomerId());
                        ancestorDetail.setTransactionType(usageType);
                        ancestorDetail.setBusinessRefNo(request.getReferenceId());
                        ancestorDetail.setTransactionAmount(cancelAmt);
                        ancestorDetail.setBeforeBalance(ancBeforeAvail);
                        ancestorDetail.setAfterBalance(ancAfterAvail);
                        ancestorDetail.setBusinessType(resolveBusinessType(request));
                        ancestorDetail.setBusinessSystem(resolveBusinessSystem(request));
                        ancestorDetail.setOperator(request.getReferenceId());
                        ancestorDetail.setRemark("下级取消预占联动: 额度#" + creditQuota.getQuotaId());
                        ancestorDetail.setCreatedBy(resolveCreatedBy(request));
                        recordQuotaUsageDetail(ancestorDetail);
                    }
                }
            }

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("取消额度预占成功");
            return response;
        }, "取消额度预占失败");
    }

    @Override
    public QuotaResponseDTO freezeQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, false);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_freeze", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            if (creditQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("可用额度不足，无法冻结");
                return response;
            }

            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = creditQuota.getAvailableQuota();
            BigDecimal newAvailableQuota = beforeAvail.subtract(request.getAmount());
            BigDecimal newFrozenQuota = LedgerSupport.nz(creditQuota.getFrozenQuota()).add(request.getAmount());

            creditQuota.setPreOccupiedNominal(LedgerSupport.nz(creditQuota.getPreOccupiedNominal()).add(request.getAmount()));
            creditQuota.setPreOccupiedExposure(LedgerSupport.nz(creditQuota.getPreOccupiedExposure()).add(request.getAmount()));
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.LOCK,
                    request.getAmount(), BigDecimal.ZERO, request.getAmount(),
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度冻结"));

            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("FREEZE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度冻结"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度冻结成功");
            return response;
        }, "额度冻结失败");
    }

    @Override
    public QuotaResponseDTO unfreezeQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, false);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_unfreeze", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            if (LedgerSupport.nz(creditQuota.getFrozenQuota()).compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("冻结额度不足，无法解冻");
                return response;
            }

            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            BigDecimal beforeAvail = creditQuota.getAvailableQuota();
            BigDecimal newAvailableQuota = beforeAvail.add(request.getAmount());
            BigDecimal newFrozenQuota = LedgerSupport.nz(creditQuota.getFrozenQuota()).subtract(request.getAmount());

            BigDecimal newPreNom = LedgerSupport.nz(creditQuota.getPreOccupiedNominal()).subtract(request.getAmount());
            if (newPreNom.compareTo(BigDecimal.ZERO) < 0) newPreNom = BigDecimal.ZERO;
            BigDecimal newPreExp = LedgerSupport.nz(creditQuota.getPreOccupiedExposure()).subtract(request.getAmount());
            if (newPreExp.compareTo(BigDecimal.ZERO) < 0) newPreExp = BigDecimal.ZERO;

            creditQuota.setPreOccupiedNominal(newPreNom);
            creditQuota.setPreOccupiedExposure(newPreExp);
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.UNLOCK,
                    request.getAmount().negate(), BigDecimal.ZERO, request.getAmount().negate(),
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度解冻"));

            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("UNFREEZE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(beforeAvail);
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度解冻"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度解冻成功");
            return response;
        }, "额度解冻失败");
    }

    @Override
    public QuotaResponseDTO enableQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, false);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_enable", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            if (hasActiveBucketLock(creditQuota.getQuotaId())) {
                response.setSuccess(false);
                response.setMessage(UqmsErrorCode.B007.getCode() + ": 存在未解除锁桶，禁止直接启用");
                return response;
            }
            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            creditQuota.setQuotaStatus("ACTIVE");
            creditQuota.setUpdatedTime(LocalDateTime.now());
            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.UNLOCK,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度启用"));

            recordQuotaUsageDetail(buildStatusDetail(request, creditQuota, "ENABLE", "额度启用"));

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度启用成功");
            return response;
        }, "额度启用失败");
    }

    @Override
    public QuotaResponseDTO disableQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, false);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_disable", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);
            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            creditQuota.setQuotaStatus("INACTIVE");
            creditQuota.setUpdatedTime(LocalDateTime.now());
            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.LOCK,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度停用"));

            recordQuotaUsageDetail(buildStatusDetail(request, creditQuota, "DISABLE", "额度停用"));
            cascadeDisableChildren(creditQuota.getQuotaId(), request, new java.util.HashSet<>());

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度停用成功");
            return response;
        }, "额度停用失败");
    }

    @Override
    public QuotaResponseDTO adjustQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, true);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_adjust", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota creditQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(creditQuota);

            BigDecimal oldTotal = creditQuota.getTotalQuota();
            BigDecimal newTotal = oldTotal.add(request.getAmount());
            BigDecimal oldAvailable = creditQuota.getAvailableQuota();
            BigDecimal newAvailable = oldAvailable.add(request.getAmount());

            if (newTotal.compareTo(BigDecimal.ZERO) < 0) {
                response.setSuccess(false);
                response.setMessage("调整后总额度不能小于0");
                return response;
            }

            BigDecimal used = LedgerSupport.nz(creditQuota.getUsedQuota());
            BigDecimal frozen = LedgerSupport.nz(creditQuota.getFrozenQuota());
            if (newTotal.compareTo(used.add(frozen)) < 0) {
                response.setSuccess(false);
                response.setMessage("调整后总额度不能小于已用与冻结额度之和");
                return response;
            }

            CreditQuota parentQuota = null;
            boolean preAllocated = false;
            if (creditQuota.getParentQuotaId() != null) {
                parentQuota = creditQuotaMapper.selectById(creditQuota.getParentQuotaId());
                if (parentQuota != null) {
                    preAllocated = isPreAllocatedQuota(creditQuota);
                    if (preAllocated) {
                        if (request.getAmount().compareTo(BigDecimal.ZERO) > 0
                                && parentQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                            response.setSuccess(false);
                            response.setMessage("父额度可用额度不足，无法调增子额度");
                            return response;
                        }
                    } else if (newTotal.compareTo(parentQuota.getTotalQuota()) > 0) {
                        response.setSuccess(false);
                        response.setMessage("调整后总额度不能超过父额度总额度");
                        return response;
                    }
                }
            }

            String beforeSnap = LedgerSupport.snapshotJson(creditQuota);
            creditQuota.setTotalQuota(newTotal);
            LedgerSupport.refreshDerivedFields(creditQuota);
            creditQuota.setAvailableQuota(newAvailable);
            creditQuota.setUpdatedTime(LocalDateTime.now());
            saveQuotaWithVersion(creditQuota);
            appendLedgerTxn(creditQuota, request, LedgerTxnType.LIMIT_REDUCE,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(creditQuota),
                    resolveRemark(request, "额度调整"));

            if (preAllocated && parentQuota != null && request.getAmount().compareTo(BigDecimal.ZERO) != 0) {
                LedgerSupport.ensureLedgerInitialized(parentQuota);
                parentQuota.setUsedQuota(LedgerSupport.nz(parentQuota.getUsedQuota()).add(request.getAmount()));
                parentQuota.setConfirmedNominal(LedgerSupport.nz(parentQuota.getConfirmedNominal()).add(request.getAmount()));
                parentQuota.setConfirmedExposure(LedgerSupport.nz(parentQuota.getConfirmedExposure()).add(request.getAmount()));
                LedgerSupport.refreshDerivedFields(parentQuota);
                parentQuota.setAvailableQuota(parentQuota.getAvailableQuota().subtract(request.getAmount()));
                parentQuota.setUpdatedTime(LocalDateTime.now());
                saveQuotaWithVersion(parentQuota);
            }

            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("ADJUST");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(oldAvailable);
            quotaUsageDetail.setAfterBalance(newAvailable);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度调整"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            fillQuotaSnapshot(response, creditQuota);
            response.setSuccess(true);
            response.setMessage("额度调整成功");
            return response;
        }, "额度调整失败");
    }

    @Override
    public QuotaResponseDTO distributeGroupQuota(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        Set<Long> lockQuotaIds = collectLockQuotaIds(request, false);
        String fallbackKey = lockQuotaIds.isEmpty() ? buildLockKey("quota_distribute_group", request) : null;

        return executeWithOrderedLocksAndTx(lockQuotaIds, fallbackKey, response, () -> {
            CreditQuota groupQuota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
            if (groupQuota == null) {
                response.setSuccess(false);
                response.setMessage("集团额度记录不存在");
                return response;
            }
            LedgerSupport.ensureLedgerInitialized(groupQuota);

            if (!"ACTIVE".equals(groupQuota.getQuotaStatus())) {
                response.setSuccess(false);
                response.setMessage("集团额度未激活，无法分配");
                return response;
            }

            String validityError = checkValidity(groupQuota);
            if (validityError != null) {
                response.setSuccess(false);
                response.setMessage("集团" + validityError + "，无法分配");
                return response;
            }

            if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                response.setSuccess(false);
                response.setMessage("分配金额必须大于0");
                return response;
            }

            String targetCustomerId = request.getReferenceId();
            if (targetCustomerId == null || targetCustomerId.isBlank()) {
                response.setSuccess(false);
                response.setMessage("必须指定分配目标子客户ID");
                return response;
            }
            if (targetCustomerId.equals(groupQuota.getCustomerId())) {
                response.setSuccess(false);
                response.setMessage("不能向集团自身分配额度");
                return response;
            }

            List<GroupRelationship> relationships = groupRelationshipMapper.selectByParentCustomerId(groupQuota.getCustomerId());
            if (relationships != null && !relationships.isEmpty()) {
                boolean activeMember = relationships.stream().anyMatch(r ->
                    targetCustomerId.equals(r.getChildCustomerId()) && "ACTIVE".equals(r.getStatus()));
                if (!activeMember) {
                    response.setSuccess(false);
                    response.setMessage("目标客户不是该集团的有效成员");
                    return response;
                }
            }

            BigDecimal ratioLimit = resolveGroupQuotaRatioLimit();
            if (ratioLimit.compareTo(BigDecimal.ZERO) > 0 && groupQuota.getTotalQuota() != null) {
                BigDecimal existingForTarget = BigDecimal.ZERO;
                List<CreditQuota> existingChildren = creditQuotaMapper.selectByParentQuotaId(groupQuota.getQuotaId());
                if (existingChildren != null) {
                    for (CreditQuota child : existingChildren) {
                        if (targetCustomerId.equals(child.getCustomerId()) && !"INACTIVE".equals(child.getQuotaStatus())) {
                            existingForTarget = existingForTarget.add(LedgerSupport.nz(child.getTotalQuota()));
                        }
                    }
                }
                BigDecimal maxAllowed = groupQuota.getTotalQuota().multiply(ratioLimit);
                if (existingForTarget.add(request.getAmount()).compareTo(maxAllowed) > 0) {
                    String pct = ratioLimit.multiply(new BigDecimal("100")).stripTrailingZeros().toPlainString();
                    response.setSuccess(false);
                    response.setMessage("分配额度超过集团单户最高比例限制(" + pct + "%)");
                    return response;
                }
            }

            if (groupQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("集团可用额度不足，无法分配");
                return response;
            }

            String beforeSnap = LedgerSupport.snapshotJson(groupQuota);
            BigDecimal beforeAvail = groupQuota.getAvailableQuota();
            BigDecimal newGroupUsedQuota = LedgerSupport.nz(groupQuota.getUsedQuota()).add(request.getAmount());
            BigDecimal newGroupAvailableQuota = beforeAvail.subtract(request.getAmount());

            groupQuota.setConfirmedNominal(LedgerSupport.nz(groupQuota.getConfirmedNominal()).add(request.getAmount()));
            groupQuota.setConfirmedExposure(LedgerSupport.nz(groupQuota.getConfirmedExposure()).add(request.getAmount()));
            groupQuota.setCumulativeDrawnNominal(LedgerSupport.nz(groupQuota.getCumulativeDrawnNominal()).add(request.getAmount()));
            groupQuota.setCumulativeDrawnExposure(LedgerSupport.nz(groupQuota.getCumulativeDrawnExposure()).add(request.getAmount()));
            LedgerSupport.refreshDerivedFields(groupQuota);
            groupQuota.setUsedQuota(newGroupUsedQuota);
            groupQuota.setAvailableQuota(newGroupAvailableQuota);
            groupQuota.setUpdatedTime(LocalDateTime.now());
            saveQuotaWithVersion(groupQuota);
            appendLedgerTxn(groupQuota, request, LedgerTxnType.DIRECT_CONFIRM,
                    request.getAmount(), BigDecimal.ZERO, request.getAmount(),
                    beforeSnap, LedgerSupport.snapshotJson(groupQuota),
                    "集团额度分配-占用集团额度");

            QuotaUsageDetail groupQuotaUsageDetail = new QuotaUsageDetail();
            groupQuotaUsageDetail.setQuotaId(groupQuota.getQuotaId());
            groupQuotaUsageDetail.setCustomerId(groupQuota.getCustomerId());
            groupQuotaUsageDetail.setTransactionType("OCCUPY");
            groupQuotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            groupQuotaUsageDetail.setTransactionAmount(request.getAmount());
            groupQuotaUsageDetail.setBeforeBalance(beforeAvail);
            groupQuotaUsageDetail.setAfterBalance(newGroupAvailableQuota);
            groupQuotaUsageDetail.setBusinessType("GROUP_QUOTA_DISTRIBUTE");
            groupQuotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            groupQuotaUsageDetail.setOperator(request.getReferenceId());
            groupQuotaUsageDetail.setRemark("集团额度分配-占用集团额度");
            groupQuotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(groupQuotaUsageDetail);

            CreditQuota subQuota = new CreditQuota();
            subQuota.setCustomerId(request.getReferenceId());
            subQuota.setQuotaType(request.getQuotaType());
            subQuota.setTotalQuota(request.getAmount());
            subQuota.setUsedQuota(BigDecimal.ZERO);
            subQuota.setAvailableQuota(request.getAmount());
            subQuota.setFrozenQuota(BigDecimal.ZERO);
            subQuota.setCurrency(groupQuota.getCurrency());
            subQuota.setQuotaLevel("PRODUCT");
            subQuota.setParentQuotaId(groupQuota.getQuotaId());
            subQuota.setEffectiveDate(LocalDateTime.now());
            subQuota.setExpireDate(groupQuota.getExpireDate());
            subQuota.setQuotaStatus("ACTIVE");
            subQuota.setGuaranteeInfo(groupQuota.getGuaranteeInfo());
            subQuota.setCreatedBy(request.getReferenceId());
            subQuota.setCreatedTime(LocalDateTime.now());
            subQuota.setUpdatedTime(LocalDateTime.now());
            creditQuotaMapper.insert(subQuota);

            QuotaUsageDetail subQuotaUsageDetail = new QuotaUsageDetail();
            subQuotaUsageDetail.setQuotaId(subQuota.getQuotaId());
            subQuotaUsageDetail.setCustomerId(subQuota.getCustomerId());
            subQuotaUsageDetail.setTransactionType("OCCUPY");
            subQuotaUsageDetail.setBusinessRefNo(request.getReferenceId() + "-SUB");
            subQuotaUsageDetail.setTransactionAmount(BigDecimal.ZERO);
            subQuotaUsageDetail.setBeforeBalance(subQuota.getAvailableQuota());
            subQuotaUsageDetail.setAfterBalance(subQuota.getAvailableQuota());
            subQuotaUsageDetail.setBusinessType("GROUP_QUOTA_DISTRIBUTE");
            subQuotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            subQuotaUsageDetail.setOperator(request.getReferenceId());
            subQuotaUsageDetail.setRemark("集团额度分配-子客户额度创建");
            subQuotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(subQuotaUsageDetail);

            fillQuotaSnapshot(response, groupQuota);
            response.setSuccess(true);
            response.setMessage("集团额度成功分配给子客户");
            return response;
        }, "集团额度分配失败");
    }

    /**
     * 预收集需要加锁的全部去重 quotaId（升序 TreeSet，防死锁）。
     */
    private Set<Long> collectLockQuotaIds(QuotaRequestDTO request, boolean includeAncestors) {
        TreeSet<Long> ids = new TreeSet<>();
        CreditQuota target = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
        if (target != null && target.getQuotaId() != null) {
            ids.add(target.getQuotaId());
            if (includeAncestors && target.getParentQuotaId() != null) {
                for (CreditQuota anc : collectAncestors(target)) {
                    if (anc.getQuotaId() != null) {
                        ids.add(anc.getQuotaId());
                    }
                }
            }
        } else if (request.getQuotaId() != null) {
            ids.add(request.getQuotaId());
        }
        return ids;
    }

    /**
     * 核心红线执行器：「先升序获取全部 Redisson RLock（启用 watchdog，不写死 30s 租约）
     * → 再开启 DB 短事务 → 校验不变量并提交事务 → finally 逆序释放锁」。
     */
    private QuotaResponseDTO executeWithOrderedLocksAndTx(Collection<Long> quotaIds,
                                                         String fallbackLockKey,
                                                         QuotaResponseDTO fallbackResponse,
                                                         Supplier<QuotaResponseDTO> action,
                                                         String errorPrefix) {
        List<RLock> acquiredLocks = new ArrayList<>();
        try {
            if (quotaIds != null && !quotaIds.isEmpty()) {
                for (Long quotaId : new TreeSet<>(quotaIds)) {
                    RLock lock = redissonClient.getLock(buildQuotaIdLockKey(quotaId));
                    lock.lock(); // 启用 Redisson watchdog 自动续期（严禁固定 30s leaseTime）
                    acquiredLocks.add(lock);
                }
            } else if (fallbackLockKey != null) {
                RLock lock = redissonClient.getLock(fallbackLockKey);
                lock.lock(); // 启用 Redisson watchdog
                acquiredLocks.add(lock);
            }

            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> {
                    QuotaResponseDTO result = action.get();
                    if (result != null && !result.isSuccess()) {
                        status.setRollbackOnly();
                    }
                    return result;
                });
            }
            return action.get();
        } catch (Exception e) {
            log.error("{}: {}", errorPrefix, e.getMessage(), e);
            markRollbackOnly();
            fallbackResponse.setSuccess(false);
            fallbackResponse.setMessage(errorPrefix + ": " + e.getMessage());
            return fallbackResponse;
        } finally {
            for (int i = acquiredLocks.size() - 1; i >= 0; i--) {
                RLock lock = acquiredLocks.get(i);
                if (lock != null && lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
        }
    }

    private boolean hasActiveBucketLock(Long quotaId) {
        if (quotaId == null) {
            return false;
        }
        if (lockBucketService != null) {
            return lockBucketService.hasActiveLocks(quotaId);
        }
        if (creditNodeLockMapper != null) {
            return creditNodeLockMapper.countActiveByQuotaId(quotaId) > 0;
        }
        return false;
    }

    /**
     * 校验四元账本六大不变量后，附带 version 乐观锁更新 t_credit_quota。
     */
    private void saveQuotaWithVersion(CreditQuota quota) {
        LedgerSupport.verifyInvariants(quota);
        if (quota.getVersion() == null) {
            quota.setVersion(0);
        }
        int updated = creditQuotaMapper.updateByIdWithVersion(quota);
        if (updated == 0) {
            throw new BusinessException(UqmsErrorCode.B024.getCode() + ": " + UqmsErrorCode.B024.getMessage());
        }
        quota.setVersion(quota.getVersion() + 1);
    }

    /**
     * 向严格只追加不可变账本流水表 t_credit_ledger_txn 写入一条完整流水。
     */
    private void appendLedgerTxn(CreditQuota quota,
                                 QuotaRequestDTO request,
                                 LedgerTxnType txnType,
                                 BigDecimal deltaNominal,
                                 BigDecimal deltaMitigant,
                                 BigDecimal deltaExposure,
                                 String beforeSnap,
                                 String afterSnap,
                                 String remark) {
        if (creditLedgerTxnMapper == null) {
            return;
        }
        String sourceSystem = request != null ? resolveBusinessSystem(request) : "MANUAL";
        String refNo = request != null ? request.getReferenceId() : null;
        String operator = request != null ? resolveCreatedBy(request) : "SYSTEM";
        String idemKey = (refNo != null && !refNo.isBlank())
                ? refNo + ":" + txnType.name() + ":" + quota.getQuotaId() + ":" + UUID.randomUUID().toString().substring(0, 8)
                : LedgerSupport.newTxnNo();
        creditLedgerTxnMapper.insert(LedgerSupport.buildLedgerTxn(
                quota, null, sourceSystem, idemKey, refNo, txnType,
                deltaNominal, deltaMitigant, deltaExposure,
                beforeSnap, afterSnap, operator, remark));
    }

    @Override
    public QuotaUsageDetail recordQuotaUsageDetail(QuotaUsageDetail quotaUsageDetail) {
        // 设置交易时间与创建时间
        if (quotaUsageDetail.getTransactionTime() == null) {
            quotaUsageDetail.setTransactionTime(LocalDateTime.now());
        }
        quotaUsageDetail.setCreatedTime(LocalDateTime.now());
        
        // 保存到数据库
        quotaUsageDetailMapper.insert(quotaUsageDetail);
        
        return quotaUsageDetail;
    }

    @Override
    public QuotaResponseDTO getTotalQuotaInfo(String customerId) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(customerId);

            if (quotas.isEmpty()) {
                response.setSuccess(false);
                response.setMessage("客户无额度记录");
                return response;
            }

            BigDecimal totalAmount = BigDecimal.ZERO;
            BigDecimal usedAmount = BigDecimal.ZERO;
            BigDecimal availableAmount = BigDecimal.ZERO;
            BigDecimal frozenAmount = BigDecimal.ZERO;

            for (CreditQuota quota : quotas) {
                if ("ACTIVE".equals(quota.getQuotaStatus())) {
                    totalAmount = totalAmount.add(quota.getTotalQuota());
                    usedAmount = usedAmount.add(quota.getUsedQuota());
                    availableAmount = availableAmount.add(quota.getAvailableQuota());
                    frozenAmount = frozenAmount.add(quota.getFrozenQuota());
                }
            }

            response.setCustomerId(customerId);
            response.setTotalAmount(totalAmount);
            response.setUsedAmount(usedAmount);
            response.setAvailableAmount(availableAmount);
            response.setFrozenAmount(frozenAmount);
            response.setStatus("ACTIVE");
            response.setSuccess(true);
            response.setMessage("获取客户总额度信息成功");

        } catch (Exception e) {
            response.setSuccess(false);
            response.setMessage("获取客户总额度信息失败: " + e.getMessage());
        }
        return response;
    }

    @Override
    public QuotaResponseDTO getGroupTotalQuotaInfo(String groupId) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            // 获取集团及其所有成员
            List<GroupRelationship> relationships = groupRelationshipMapper.selectByParentCustomerId(groupId);
            
            // 包括集团本身
            List<CreditQuota> groupQuotas = creditQuotaMapper.selectByCustomerId(groupId);

            BigDecimal totalAmount = BigDecimal.ZERO;
            BigDecimal usedAmount = BigDecimal.ZERO;
            BigDecimal availableAmount = BigDecimal.ZERO;
            BigDecimal frozenAmount = BigDecimal.ZERO;

            // 计算集团本身的额度
            for (CreditQuota quota : groupQuotas) {
                if ("ACTIVE".equals(quota.getQuotaStatus()) && "GROUP".equals(quota.getQuotaLevel())) {
                    totalAmount = totalAmount.add(quota.getTotalQuota());
                    usedAmount = usedAmount.add(quota.getUsedQuota());
                    availableAmount = availableAmount.add(quota.getAvailableQuota());
                    frozenAmount = frozenAmount.add(quota.getFrozenQuota());
                }
            }

            // 计算成员额度
            for (GroupRelationship relationship : relationships) {
                String memberId = relationship.getChildCustomerId();
                List<CreditQuota> memberQuotas = creditQuotaMapper.selectByCustomerId(memberId);
                
                for (CreditQuota quota : memberQuotas) {
                    if ("ACTIVE".equals(quota.getQuotaStatus())) {
                        totalAmount = totalAmount.add(quota.getTotalQuota());
                        usedAmount = usedAmount.add(quota.getUsedQuota());
                        availableAmount = availableAmount.add(quota.getAvailableQuota());
                        frozenAmount = frozenAmount.add(quota.getFrozenQuota());
                    }
                }
            }

            response.setCustomerId(groupId);
            response.setTotalAmount(totalAmount);
            response.setUsedAmount(usedAmount);
            response.setAvailableAmount(availableAmount);
            response.setFrozenAmount(frozenAmount);
            response.setStatus("ACTIVE");
            response.setSuccess(true);
            response.setMessage("获取集团总额度信息成功");

        } catch (Exception e) {
            response.setSuccess(false);
            response.setMessage("获取集团总额度信息失败: " + e.getMessage());
        }
        return response;
    }

    @Override
    public QuotaResponseDTO getGroupMemberQuotas(String groupId) {
        try {
            QuotaResponseDTO response = new QuotaResponseDTO();
            List<GroupRelationship> relationships = groupRelationshipMapper.selectByParentCustomerId(groupId);
            List<GroupMemberQuotaDTO> memberQuotas = new java.util.ArrayList<>();
            BigDecimal groupTotal = BigDecimal.ZERO;
            BigDecimal groupUsed = BigDecimal.ZERO;
            BigDecimal groupAvailable = BigDecimal.ZERO;
            BigDecimal groupFrozen = BigDecimal.ZERO;

            if (relationships != null) {
                for (GroupRelationship rel : relationships) {
                    String memberId = rel.getChildCustomerId();
                    GroupMemberQuotaDTO dto = new GroupMemberQuotaDTO();
                    dto.setCustomerId(memberId);
                    CustomerInfo customer = customerInfoMapper.selectById(memberId);
                    if (customer != null) {
                        dto.setCustomerName(customer.getCustomerName());
                    }
                    dto.setRelationshipType(rel.getRelationshipType());
                    dto.setControlRatio(rel.getControlRatio());
                    dto.setRelationshipStatus(rel.getStatus());

                    List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(memberId);
                    if (quotas != null) {
                        dto.setQuotas(quotas);
                        dto.setQuotaCount(quotas.size());
                        for (CreditQuota q : quotas) {
                            if ("ACTIVE".equals(q.getQuotaStatus())) {
                                BigDecimal t = q.getTotalQuota() != null ? q.getTotalQuota() : BigDecimal.ZERO;
                                BigDecimal u = q.getUsedQuota() != null ? q.getUsedQuota() : BigDecimal.ZERO;
                                BigDecimal a = q.getAvailableQuota() != null ? q.getAvailableQuota() : BigDecimal.ZERO;
                                BigDecimal f = q.getFrozenQuota() != null ? q.getFrozenQuota() : BigDecimal.ZERO;
                                dto.setTotalQuota(dto.getTotalQuota().add(t));
                                dto.setUsedQuota(dto.getUsedQuota().add(u));
                                dto.setAvailableQuota(dto.getAvailableQuota().add(a));
                                dto.setFrozenQuota(dto.getFrozenQuota().add(f));
                            }
                        }
                    }
                    groupTotal = groupTotal.add(dto.getTotalQuota());
                    groupUsed = groupUsed.add(dto.getUsedQuota());
                    groupAvailable = groupAvailable.add(dto.getAvailableQuota());
                    groupFrozen = groupFrozen.add(dto.getFrozenQuota());
                    memberQuotas.add(dto);
                }
            }

            response.setCustomerId(groupId);
            response.setTotalAmount(groupTotal);
            response.setUsedAmount(groupUsed);
            response.setAvailableAmount(groupAvailable);
            response.setFrozenAmount(groupFrozen);
            response.setSuccess(true);
            response.setMessage("获取集团成员额度成功");
            response.setData(memberQuotas);
            return response;
        } catch (Exception e) {
            log.error("Failed to get group member quotas", e);
            QuotaResponseDTO response = new QuotaResponseDTO();
            response.setSuccess(false);
            response.setMessage("获取集团成员额度失败");
            return response;
        }
    }

    // 风险监控
    @Override
    public RiskMonitoringIndex createRiskMonitoringIndex(RiskMonitoringIndex riskMonitoringIndex) {
        try {
            riskMonitoringIndex.setCreatedTime(LocalDateTime.now());
            riskMonitoringIndexMapper.insert(riskMonitoringIndex);
            return riskMonitoringIndex;
        } catch (Exception e) {
            log.error("Failed to create risk monitoring index", e);
            return null;
        }
    }

    @Override
    public RiskMonitoringIndex updateRiskMonitoringIndex(RiskMonitoringIndex riskMonitoringIndex) {
        try {
            riskMonitoringIndexMapper.updateById(riskMonitoringIndex);
            return riskMonitoringIndex;
        } catch (Exception e) {
            log.error("Failed to update risk monitoring index", e);
            return null;
        }
    }

    @Override
    public List<RiskMonitoringIndex> getRiskMonitoringIndexesByCustomer(String customerId) {
        return riskMonitoringIndexMapper.selectByCustomerId(customerId);
    }

    @Override
    public List<RiskMonitoringIndex> checkRiskIndexesByCustomer(String customerId) {
        List<RiskMonitoringIndex> indices = riskMonitoringIndexMapper.selectByCustomerId(customerId);
        List<RiskWarning> existingWarnings = riskWarningMapper.selectByCustomerId(customerId);
        List<RiskMonitoringIndex> exceeded = new java.util.ArrayList<>();
        for (RiskMonitoringIndex index : indices) {
            if (isExceeded(index)) {
                exceeded.add(index);
                ensureAutoWarning(existingWarnings, index);
            }
        }
        return exceeded;
    }

    /** 指标值是否超过阈值（读取 compareOp：GT/LT，默认向后兼容 GT；阈值未配置时不判定） */
    boolean isExceeded(RiskMonitoringIndex index) {
        if (index == null || index.getIndexValue() == null || index.getThresholdValue() == null) {
            return false;
        }
        if ("LT".equalsIgnoreCase(index.getCompareOp())) {
            return index.getIndexValue().compareTo(index.getThresholdValue()) < 0;
        }
        return index.getIndexValue().compareTo(index.getThresholdValue()) > 0;
    }

    /** 超阈值自动生成预警；同客户同指标已有未处理预警时不重复生成 */
    private void ensureAutoWarning(List<RiskWarning> existingWarnings, RiskMonitoringIndex index) {
        String warningCode = "AUTO_" + index.getIndexCode();
        boolean duplicate = existingWarnings.stream().anyMatch(w ->
            warningCode.equals(w.getWarningCode())
                && ("UNHANDLED".equals(w.getWarningStatus()) || "HANDLING".equals(w.getWarningStatus())));
        if (duplicate) {
            return;
        }
        RiskWarning warning = new RiskWarning();
        warning.setCustomerId(index.getCustomerId());
        warning.setWarningType("CONCENTRATION".equals(index.getIndexType()) ? "CONCENTRATION" : "FINANCIAL");
        warning.setWarningCode(warningCode);
        warning.setWarningTitle("指标超限预警：" + index.getIndexName());
        warning.setWarningContent("指标[" + index.getIndexName() + "]当前值 " + index.getIndexValue()
            + " 已超过阈值 " + index.getThresholdValue() + "，请及时核查。");
        warning.setRiskLevel(index.getRiskLevel() != null ? index.getRiskLevel() : "HIGH");
        warning.setWarningStatus("UNHANDLED");
        warning.setWarningDate(LocalDateTime.now());
        warning.setCreatedBy("SYSTEM");
        warning.setCreatedTime(LocalDateTime.now());
        riskWarningMapper.insert(warning);
    }

    // 风险预警
    @Override
    public RiskWarning createRiskWarning(RiskWarning riskWarning) {
        try {
            riskWarning.setCreatedTime(LocalDateTime.now());
            riskWarning.setWarningDate(LocalDateTime.now());
            riskWarningMapper.insert(riskWarning);
            return riskWarning;
        } catch (Exception e) {
            log.error("Failed to create risk warning", e);
            return null;
        }
    }

    @Override
    public RiskWarning updateRiskWarning(RiskWarning riskWarning) {
        try {
            riskWarning.setUpdatedTime(LocalDateTime.now());
            riskWarningMapper.updateById(riskWarning);
            return riskWarning;
        } catch (Exception e) {
            log.error("Failed to update risk warning", e);
            return null;
        }
    }

    @Override
    public List<RiskWarning> getRiskWarningsByCustomer(String customerId) {
        return riskWarningMapper.selectByCustomerId(customerId);
    }

    @Override
    public RiskWarning handleRiskWarning(Long warningId, RiskWarning riskWarning) {
        try {
            RiskWarning warning = riskWarningMapper.selectById(warningId);
            if (warning != null) {
                warning.setHandler(riskWarning.getHandler());
                warning.setHandleResult(riskWarning.getHandleResult());
                warning.setHandleTime(LocalDateTime.now());
                warning.setWarningStatus(riskWarning.getWarningStatus() != null ? riskWarning.getWarningStatus() : "HANDLED");
                riskWarningMapper.updateById(warning);
                return warning;
            }
            return null;
        } catch (Exception e) {
            log.error("Failed to handle risk warning", e);
            return null;
        }
    }

    // 审批流程
    @Override
    public ApprovalProcess createApprovalProcess(ApprovalProcess approvalProcess) {
        try {
            String processId = "PROC" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            approvalProcess.setProcessId(processId);
            approvalProcess.setStartTime(LocalDateTime.now());
            approvalProcess.setProcessStatus("RUNNING");
            approvalProcess.setCreatedTime(LocalDateTime.now());

            // 默认三级审批节点：经办复核 → 风控审批 → 有权审批人
            String[][] nodeDefs = {{"经办复核", "OPERATOR"}, {"风控审批", "RISK"}, {"有权审批人", "APPROVER"}};
            approvalProcess.setCurrentNode(nodeDefs[0][0]);
            approvalProcess.setCurrentAssignee(nodeDefs[0][0]);
            approvalProcessMapper.insert(approvalProcess);

            LocalDateTime now = LocalDateTime.now();
            for (int i = 0; i < nodeDefs.length; i++) {
                ApprovalNode node = new ApprovalNode();
                node.setProcessId(processId);
                node.setNodeName(nodeDefs[i][0]);
                node.setNodeType("APPROVAL");
                node.setAssigneeType("ROLE");
                node.setAssigneeId(nodeDefs[i][1]);
                node.setAssigneeName(nodeDefs[i][0]);
                node.setNodeStatus(i == 0 ? "RUNNING" : "PENDING");
                if (i == 0) {
                    node.setStartTime(now);
                }
                node.setCreatedTime(now);
                approvalNodeMapper.insert(node);
            }
            return approvalProcess;
        } catch (Exception e) {
            log.error("Failed to create approval process", e);
            return null;
        }
    }

    @Override
    public ApprovalProcess updateApprovalProcess(ApprovalProcess approvalProcess) {
        try {
            approvalProcess.setUpdatedTime(LocalDateTime.now());
            approvalProcessMapper.updateById(approvalProcess);
            return approvalProcess;
        } catch (Exception e) {
            log.error("Failed to update approval process", e);
            return null;
        }
    }

    @Override
    public ApprovalProcess getApprovalProcessById(String processId) {
        return approvalProcessMapper.selectById(processId);
    }

    @Override
    public ApprovalNode completeApprovalNode(Long nodeId, ApprovalNode approvalNode) {
        ApprovalNode node = approvalNodeMapper.selectById(nodeId);
        if (node == null) {
            throw new com.bank.creditquota.common.BusinessException("审批节点不存在");
        }
        if ("COMPLETED".equals(node.getNodeStatus())) {
            throw new com.bank.creditquota.common.BusinessException("节点已处理，请勿重复审批");
        }
        LocalDateTime now = LocalDateTime.now();
        node.setApproveResult(approvalNode.getApproveResult());
        node.setApproveOpinion(approvalNode.getApproveOpinion());
        node.setEndTime(now);
        node.setNodeStatus("COMPLETED");
        node.setUpdatedTime(now);
        if (node.getStartTime() != null) {
            long duration = java.time.Duration.between(node.getStartTime(), now).toMinutes();
            node.setDurationMinutes((int) duration);
        }
        approvalNodeMapper.updateById(node);

        // 推进审批流程：拒绝→终止；通过→下一节点或流程完成并触发业务动作
        ApprovalProcess process = approvalProcessMapper.selectById(node.getProcessId());
        if (process == null) {
            return node;
        }
        List<ApprovalNode> nodes = new java.util.ArrayList<>(approvalNodeMapper.selectByProcessId(process.getProcessId()));
        nodes.sort(java.util.Comparator.comparing(ApprovalNode::getNodeId));

        if ("REJECTED".equals(node.getApproveResult())) {
            process.setProcessStatus("REJECTED");
            process.setEndTime(now);
            for (ApprovalNode other : nodes) {
                if ("PENDING".equals(other.getNodeStatus()) || "RUNNING".equals(other.getNodeStatus())) {
                    other.setNodeStatus("CANCELLED");
                    other.setUpdatedTime(now);
                    approvalNodeMapper.updateById(other);
                }
            }
            writeBackBusinessResult(process, "REJECTED");
        } else {
            ApprovalNode next = nodes.stream()
                .filter(n -> "PENDING".equals(n.getNodeStatus()))
                .findFirst().orElse(null);
            if (next != null) {
                next.setNodeStatus("RUNNING");
                next.setStartTime(now);
                next.setUpdatedTime(now);
                approvalNodeMapper.updateById(next);
                process.setCurrentNode(next.getNodeName());
                process.setCurrentAssignee(next.getAssigneeName());
            } else {
                process.setProcessStatus("COMPLETED");
                process.setEndTime(now);
                writeBackBusinessResult(process, "APPROVED");
            }
        }
        process.setUpdatedTime(now);
        approvalProcessMapper.updateById(process);
        return node;
    }

    /** 审批结束后回写业务单据状态，并按业务类型触发后续动作 */
    private void writeBackBusinessResult(ApprovalProcess process, String result) {
        String businessType = process.getBusinessType();
        String businessId = process.getBusinessId();
        if (businessId == null || businessId.isBlank()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if ("QUOTA_CREATE".equals(businessType)) {
            CreditApplication application = creditApplicationMapper.selectById(businessId);
            if (application != null) {
                application.setStatus(result);
                application.setApproveResult(result);
                application.setApproveDate(now);
                application.setUpdatedTime(now);
                creditApplicationMapper.updateById(application);
                if ("APPROVED".equals(result)) {
                    createQuotaFromApplication(application);
                }
            }
        } else if ("QUOTA_FREEZE".equals(businessType) && "APPROVED".equals(result)) {
            try {
                creditQuotaMapper.updateQuotaStatus(Long.parseLong(businessId), "FROZEN");
            } catch (NumberFormatException e) {
                log.warn("QUOTA_FREEZE 业务ID无法解析为额度ID: {}", businessId);
            }
        } else if ("USAGE".equals(businessType)) {
            UsageApplication usage = usageApplicationMapper.selectById(businessId);
            if (usage != null) {
                usage.setStatus(result);
                usage.setUpdatedTime(now);
                usageApplicationMapper.updateById(usage);
                if ("APPROVED".equals(result) && usage.getQuotaId() != null) {
                    CreditQuota quota = creditQuotaMapper.selectById(usage.getQuotaId());
                    if (quota != null) {
                        QuotaRequestDTO req = new QuotaRequestDTO();
                        req.setCustomerId(quota.getCustomerId());
                        req.setQuotaType(quota.getQuotaType());
                        req.setAmount(usage.getUsageAmount());
                        req.setReferenceId("USAGE_" + usage.getUsageId());
                        occupyQuota(req);
                    }
                }
            }
        }
        // QUOTA_ADJUST：流程完成后由额度管理页执行具体调整（流程本身不含调整金额）
    }

    /** 授信申请审批通过后自动创建额度 */
    private void createQuotaFromApplication(CreditApplication application) {
        LocalDateTime now = LocalDateTime.now();
        CreditQuota quota = new CreditQuota();
        quota.setCustomerId(application.getCustomerId());
        quota.setQuotaType("CREDIT_LINE");
        quota.setQuotaSubtype(application.getApplicationType());
        quota.setTotalQuota(application.getApplicationAmount());
        quota.setUsedQuota(BigDecimal.ZERO);
        quota.setFrozenQuota(BigDecimal.ZERO);
        quota.setAvailableQuota(application.getApplicationAmount());
        quota.setCurrency(application.getCurrency() != null ? application.getCurrency() : "CNY");
        quota.setQuotaLevel("CUSTOMER");
        quota.setEffectiveDate(now);
        quota.setExpireDate(now.plusMonths(application.getTermMonths() != null ? application.getTermMonths() : 12));
        quota.setQuotaStatus("ACTIVE");
        quota.setCreatedBy("SYSTEM");
        quota.setCreatedTime(now);
        creditQuotaMapper.insert(quota);
    }

    @Override
    public List<ApprovalNode> getApprovalNodesByProcess(String processId) {
        return approvalNodeMapper.selectByProcessId(processId);
    }

    // 列表查询
    @Override
    public List<CreditQuota> getAllCreditQuotas() {
        return creditQuotaMapper.selectAll();
    }

    @Override
    public List<RiskMonitoringIndex> getAllRiskMonitoringIndexes() {
        return riskMonitoringIndexMapper.selectAll();
    }

    @Override
    public List<RiskWarning> getAllRiskWarnings() {
        return riskWarningMapper.selectAll();
    }

    @Override
    public List<ApprovalProcess> getAllApprovalProcesses() {
        return approvalProcessMapper.selectAll();
    }

    // ==================== 新增能力 ====================

    @Override
    public QuotaResponseDTO checkQuotaDetailed(QuotaRequestDTO request) {
        QuotaResponseDTO response = new QuotaResponseDTO();
        CreditQuota quota = resolveTargetQuotaSafely(request, QuotaOpMode.QUERY);
        if (quota == null) {
            response.setSuccess(false);
            response.setMessage("客户额度记录不存在");
            return response;
        }
        fillQuotaSnapshot(response, quota);
        if (!"ACTIVE".equals(quota.getQuotaStatus())) {
            response.setSuccess(false);
            response.setMessage("额度未激活（当前状态：" + quota.getQuotaStatus() + "）");
            return response;
        }
        String validityError = checkValidity(quota);
        if (validityError != null) {
            response.setSuccess(false);
            response.setMessage(validityError);
            return response;
        }
        if (request.getAmount() != null && quota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
            response.setSuccess(false);
            response.setMessage("额度不足，可用额度 " + quota.getAvailableQuota());
            return response;
        }
        if (quota.getParentQuotaId() != null) {
            String ancestorError = validateAncestors(quota, request.getAmount(), true);
            if (ancestorError != null) {
                response.setSuccess(false);
                response.setMessage(ancestorError);
                return response;
            }
        }
        response.setSuccess(true);
        response.setMessage("额度充足");
        return response;
    }

    /**
     * 业务类型：入参优先，其次按业务系统字典兜底，最后落到 CREDIT。
     * 报表按业务类型统计结构占比，不能全靠调用方自觉传值。
     */
    private String resolveBusinessType(QuotaRequestDTO request) {
        if (request.getBusinessType() != null && !request.getBusinessType().isBlank()) {
            return request.getBusinessType();
        }
        String bySystem = request.getBusinessSystem() == null || request.getBusinessSystem().isBlank()
                ? null
                : com.bank.creditquota.report.ReportMetrics.BUSINESS_SYSTEM_DEFAULT_TYPE
                        .get(request.getBusinessSystem());
        return bySystem != null ? bySystem : "CREDIT";
    }

    /** 来源业务系统：未传则记 MANUAL（手工/管理端操作），保证报表可按来源分组且有空组说明 */
    private String resolveBusinessSystem(QuotaRequestDTO request) {
        return request.getBusinessSystem() != null && !request.getBusinessSystem().isBlank()
                ? request.getBusinessSystem() : "MANUAL";
    }

    /** 流水创建人：调用方标识优先（演示数据传 DEMO），便于整批识别与回滚 */
    private String resolveCreatedBy(QuotaRequestDTO request) {
        if (request.getCreatedBy() != null && !request.getCreatedBy().isBlank()) {
            return request.getCreatedBy();
        }
        return request.getReferenceId() != null && !request.getReferenceId().isBlank()
                ? request.getReferenceId() : "system";
    }

    private String resolveRemark(QuotaRequestDTO request, String fallback) {
        return request.getRemarks() != null && !request.getRemarks().isBlank() ? request.getRemarks() : fallback;
    }

    /** 启用/停用类操作的流水：金额为 0，前后余额取当前可用额度 */
    private QuotaUsageDetail buildStatusDetail(QuotaRequestDTO request, CreditQuota quota,
                                               String transactionType, String defaultRemark) {
        QuotaUsageDetail detail = new QuotaUsageDetail();
        detail.setQuotaId(quota.getQuotaId());
        detail.setCustomerId(quota.getCustomerId());
        detail.setTransactionType(transactionType);
        detail.setBusinessRefNo(request.getReferenceId());
        detail.setTransactionAmount(BigDecimal.ZERO);
        detail.setBeforeBalance(quota.getAvailableQuota());
        detail.setAfterBalance(quota.getAvailableQuota());
        detail.setBusinessType(resolveBusinessType(request));
        detail.setBusinessSystem(resolveBusinessSystem(request));
        detail.setOperator(request.getReferenceId());
        detail.setRemark(resolveRemark(request, defaultRemark));
        detail.setCreatedBy(resolveCreatedBy(request));
        return detail;
    }

    /** 有效期校验：返回 null 表示在有效期内 */
    private String checkValidity(CreditQuota quota) {
        LocalDateTime now = LocalDateTime.now();
        if (quota.getEffectiveDate() != null && quota.getEffectiveDate().isAfter(now)) {
            return "额度尚未生效";
        }
        if (quota.getExpireDate() != null && quota.getExpireDate().isBefore(now)) {
            return "额度已过期";
        }
        return null;
    }

    /** 将额度当前快照填入响应 */
    private void fillQuotaSnapshot(QuotaResponseDTO response, CreditQuota quota) {
        response.setQuotaId(quota.getQuotaId());
        response.setCustomerId(quota.getCustomerId());
        response.setQuotaType(quota.getQuotaType());
        response.setTotalAmount(quota.getTotalQuota());
        response.setUsedAmount(quota.getUsedQuota());
        response.setAvailableAmount(quota.getAvailableQuota());
        response.setFrozenAmount(quota.getFrozenQuota());
        response.setCurrency(quota.getCurrency());
        response.setQuotaLevel(quota.getQuotaLevel());
        response.setStatus(quota.getQuotaStatus());
    }

    @Override
    public void deleteCustomer(String customerId) {
        CustomerInfo customer = customerInfoMapper.selectById(customerId);
        if (customer == null) {
            throw new com.bank.creditquota.common.BusinessException("客户不存在");
        }
        if (!creditQuotaMapper.selectByCustomerId(customerId).isEmpty()) {
            throw new com.bank.creditquota.common.BusinessException("客户存在额度记录，禁止删除");
        }
        if (!creditApplicationMapper.selectByCustomerId(customerId).isEmpty()) {
            throw new com.bank.creditquota.common.BusinessException("客户存在授信申请，禁止删除");
        }
        if (!usageApplicationMapper.selectByCustomerId(customerId).isEmpty()) {
            throw new com.bank.creditquota.common.BusinessException("客户存在用信申请，禁止删除");
        }
        customerInfoMapper.deleteById(customerId);
    }

    @Override
    public void deleteQuota(Long quotaId) {
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        if (quota == null) {
            throw new com.bank.creditquota.common.BusinessException("额度不存在");
        }
        boolean used = quota.getUsedQuota() != null && quota.getUsedQuota().compareTo(BigDecimal.ZERO) > 0;
        boolean frozen = quota.getFrozenQuota() != null && quota.getFrozenQuota().compareTo(BigDecimal.ZERO) > 0;
        if (used || frozen) {
            throw new com.bank.creditquota.common.BusinessException("额度存在占用或冻结，禁止删除");
        }
        creditQuotaMapper.deleteById(quotaId);
    }

    @Override
    public List<RiskMonitoringIndex> checkAllRiskIndexes() {
        List<RiskMonitoringIndex> all = riskMonitoringIndexMapper.selectAll();
        java.util.Map<String, List<RiskMonitoringIndex>> byCustomer = all.stream()
            .filter(i -> i.getCustomerId() != null)
            .collect(java.util.stream.Collectors.groupingBy(RiskMonitoringIndex::getCustomerId));
        List<RiskMonitoringIndex> exceeded = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, List<RiskMonitoringIndex>> entry : byCustomer.entrySet()) {
            List<RiskWarning> existingWarnings = riskWarningMapper.selectByCustomerId(entry.getKey());
            for (RiskMonitoringIndex index : entry.getValue()) {
                if (isExceeded(index)) {
                    exceeded.add(index);
                    ensureAutoWarning(existingWarnings, index);
                }
            }
        }
        return exceeded;
    }

    @Override
    public com.bank.creditquota.dto.PageResult<CustomerInfo> pageCustomers(int pageNum, int pageSize, String keyword,
                                                                         String customerType, String status) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        long total = customerInfoMapper.countPage(keyword, customerType, status);
        List<CustomerInfo> list = customerInfoMapper.selectPage((page - 1) * size, size, keyword, customerType, status);
        return new com.bank.creditquota.dto.PageResult<>(list, total, page, size);
    }

    @Override
    public com.bank.creditquota.dto.PageResult<CreditQuota> pageQuotas(int pageNum, int pageSize, String customerId,
                                                                       String quotaType, String quotaStatus) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        long total = creditQuotaMapper.countPage(customerId, quotaType, quotaStatus);
        List<CreditQuota> list = creditQuotaMapper.selectPage((page - 1) * size, size, customerId, quotaType, quotaStatus);
        return new com.bank.creditquota.dto.PageResult<>(list, total, page, size);
    }

    @Override
    public com.bank.creditquota.dto.PageResult<RiskWarning> pageRiskWarnings(int pageNum, int pageSize, String status,
                                                                             String riskLevel, String customerId) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        long total = riskWarningMapper.countPage(status, riskLevel, customerId);
        List<RiskWarning> list = riskWarningMapper.selectPage((page - 1) * size, size, status, riskLevel, customerId);
        return new com.bank.creditquota.dto.PageResult<>(list, total, page, size);
    }

    @Override
    public com.bank.creditquota.dto.PageResult<ApprovalProcess> pageApprovalProcesses(int pageNum, int pageSize, String status,
                                                                                      String businessType) {
        int page = Math.max(pageNum, 1);
        int size = Math.min(Math.max(pageSize, 1), 200);
        long total = approvalProcessMapper.countPage(status, businessType);
        List<ApprovalProcess> list = approvalProcessMapper.selectPage((page - 1) * size, size, status, businessType);
        return new com.bank.creditquota.dto.PageResult<>(list, total, page, size);
    }

    // ==================== 多层管控体系核心支撑 ====================

    @Override
    public QuotaHierarchyDTO getQuotaHierarchy(Long quotaId) {
        CreditQuota current = creditQuotaMapper.selectById(quotaId);
        if (current == null) {
            return null;
        }
        QuotaHierarchyDTO dto = new QuotaHierarchyDTO();
        dto.setCurrentQuota(current);
        dto.setAllocationMode(isPreAllocatedQuota(current) ? "PRE_ALLOCATED" : "SHARED_CEILING");

        List<CreditQuota> ancestorsUp = collectAncestors(current);
        List<CreditQuota> ancestorsTopDown = new java.util.ArrayList<>(ancestorsUp);
        java.util.Collections.reverse(ancestorsTopDown);
        dto.setAncestors(ancestorsTopDown);

        CreditQuota root = ancestorsTopDown.isEmpty() ? current : ancestorsTopDown.get(0);
        dto.setTree(buildHierarchyTree(root, new java.util.HashSet<>()));

        List<CreditQuota> directChildren = creditQuotaMapper.selectByParentQuotaId(current.getQuotaId());
        if (directChildren != null) {
            BigDecimal childSum = BigDecimal.ZERO;
            int activeCount = 0;
            for (CreditQuota child : directChildren) {
                if (child.getTotalQuota() != null) {
                    childSum = childSum.add(child.getTotalQuota());
                }
                if ("ACTIVE".equals(child.getQuotaStatus())) {
                    activeCount++;
                }
            }
            dto.setTotalChildQuota(childSum);
            dto.setActiveChildCount(activeCount);
        }
        return dto;
    }

    @Override
    public List<QuotaHierarchyNodeDTO> getCustomerQuotaHierarchy(String customerId) {
        List<CreditQuota> quotas = creditQuotaMapper.selectByCustomerId(customerId);
        List<QuotaHierarchyNodeDTO> result = new java.util.ArrayList<>();
        if (quotas == null) {
            return result;
        }
        for (CreditQuota q : quotas) {
            result.add(buildHierarchyTree(q, new java.util.HashSet<>()));
        }
        return result;
    }

    private QuotaHierarchyNodeDTO buildHierarchyTree(CreditQuota quota, java.util.Set<Long> visited) {
        QuotaHierarchyNodeDTO node = new QuotaHierarchyNodeDTO();
        node.setQuotaId(quota.getQuotaId());
        node.setCustomerId(quota.getCustomerId());
        if (quota.getCustomerId() != null && customerInfoMapper != null) {
            CustomerInfo customer = customerInfoMapper.selectById(quota.getCustomerId());
            if (customer != null) {
                node.setCustomerName(customer.getCustomerName());
            }
        }
        node.setQuotaType(quota.getQuotaType());
        node.setQuotaSubtype(quota.getQuotaSubtype());
        node.setQuotaLevel(quota.getQuotaLevel());
        node.setParentQuotaId(quota.getParentQuotaId());
        node.setAllocationMode(isPreAllocatedQuota(quota) ? "PRE_ALLOCATED" : "SHARED_CEILING");
        node.setTotalQuota(quota.getTotalQuota());
        node.setUsedQuota(quota.getUsedQuota());
        node.setAvailableQuota(quota.getAvailableQuota());
        node.setFrozenQuota(quota.getFrozenQuota());
        node.setCurrency(quota.getCurrency());
        node.setQuotaStatus(quota.getQuotaStatus());
        node.setEffectiveDate(quota.getEffectiveDate());
        node.setExpireDate(quota.getExpireDate());

        if (quota.getQuotaId() != null && visited.add(quota.getQuotaId())) {
            List<CreditQuota> children = creditQuotaMapper.selectByParentQuotaId(quota.getQuotaId());
            if (children != null) {
                for (CreditQuota child : children) {
                    if (child.getQuotaId() == null || !visited.contains(child.getQuotaId())) {
                        node.getChildren().add(buildHierarchyTree(child, visited));
                    }
                }
            }
        }
        return node;
    }

    private CreditQuota resolveTargetQuota(QuotaRequestDTO request, QuotaOpMode opMode) {
        DataRealm realm = DataRealm.fromStringOrDefault(request.getRealm());
        return getQuotaResolver().resolve(
                opMode, realm, request.getQuotaId(),
                request.getCustomerId(), request.getQuotaType(), request.getCurrency());
    }

    private CreditQuota resolveTargetQuotaSafely(QuotaRequestDTO request, QuotaOpMode opMode) {
        try {
            return resolveTargetQuota(request, opMode);
        } catch (BusinessException be) {
            return null;
        }
    }

    private QuotaResolver getQuotaResolver() {
        if (quotaResolver != null) {
            return quotaResolver;
        }
        return new QuotaResolver(creditQuotaMapper, customerInfoMapper, simEnabled);
    }

    private String buildLockKey(String prefix, QuotaRequestDTO request) {
        // 统一按额度维度加锁，避免 occupy/release/preoccupy/freeze/adjust 等不同操作因前缀不同而并发冲突
        if (request.getQuotaId() != null) {
            return buildQuotaIdLockKey(request.getQuotaId());
        }
        return "quota_lock_" + request.getCustomerId() + "_" + request.getQuotaType();
    }

    private String buildQuotaIdLockKey(Long quotaId) {
        return "quota_lock_id_" + quotaId;
    }

    private List<CreditQuota> sortByQuotaId(List<CreditQuota> quotas) {
        List<CreditQuota> sorted = new java.util.ArrayList<>(quotas);
        sorted.sort(java.util.Comparator.comparing(CreditQuota::getQuotaId,
            java.util.Comparator.nullsLast(Long::compareTo)));
        return sorted;
    }

    private void markRollbackOnly() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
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

    private List<CreditQuota> collectAncestors(CreditQuota quota) {
        List<CreditQuota> ancestors = new java.util.ArrayList<>();
        if (quota == null || quota.getParentQuotaId() == null) {
            return ancestors;
        }
        java.util.Set<Long> visited = new java.util.HashSet<>();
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

    private String validateAncestors(CreditQuota quota, BigDecimal requiredAmount, boolean checkAvailable) {
        if (quota == null || quota.getParentQuotaId() == null) {
            return null;
        }
        boolean cascadeDownstream = !isPreAllocatedQuota(quota);
        java.util.Set<Long> visited = new java.util.HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                return "上级父额度(" + parentId + ")不存在";
            }
            if (!"ACTIVE".equals(parent.getQuotaStatus())) {
                return "上级额度(" + parent.getQuotaId() + ")未激活（当前状态：" + parent.getQuotaStatus() + "）";
            }
            String validityError = checkValidity(parent);
            if (validityError != null) {
                return "上级额度(" + parent.getQuotaId() + ")" + validityError;
            }
            if (checkAvailable && cascadeDownstream && requiredAmount != null
                    && parent.getAvailableQuota().compareTo(requiredAmount) < 0) {
                return "上级额度(" + parent.getQuotaId() + ")可用额度不足";
            }
            if (isPreAllocatedQuota(parent)) {
                cascadeDownstream = false;
            }
            parentId = parent.getParentQuotaId();
        }
        return null;
    }

    private List<CreditQuota> getSharedCeilingAncestorsToCascade(CreditQuota quota) {
        List<CreditQuota> result = new java.util.ArrayList<>();
        if (quota == null || quota.getParentQuotaId() == null || isPreAllocatedQuota(quota)) {
            return result;
        }
        java.util.Set<Long> visited = new java.util.HashSet<>();
        if (quota.getQuotaId() != null) {
            visited.add(quota.getQuotaId());
        }
        Long parentId = quota.getParentQuotaId();
        while (parentId != null && visited.add(parentId)) {
            CreditQuota parent = creditQuotaMapper.selectById(parentId);
            if (parent == null) {
                break;
            }
            result.add(parent);
            if (isPreAllocatedQuota(parent)) {
                break;
            }
            parentId = parent.getParentQuotaId();
        }
        return result;
    }

    private void cascadeDisableChildren(Long parentQuotaId, QuotaRequestDTO request, java.util.Set<Long> visited) {
        if (parentQuotaId == null || !visited.add(parentQuotaId)) {
            return;
        }
        List<CreditQuota> children = creditQuotaMapper.selectByParentQuotaId(parentQuotaId);
        if (children == null || children.isEmpty()) {
            return;
        }
        for (CreditQuota child : children) {
            if (!"INACTIVE".equals(child.getQuotaStatus())) {
                child.setQuotaStatus("INACTIVE");
                child.setUpdatedTime(LocalDateTime.now());
                creditQuotaMapper.updateById(child);
                recordQuotaUsageDetail(buildStatusDetail(request, child, "DISABLE",
                    "上级额度停用联动: 额度#" + parentQuotaId));
            }
            cascadeDisableChildren(child.getQuotaId(), request, visited);
        }
    }

    private String validateProductQuotaRule(CreditQuota quota, BigDecimal amount, boolean isPreOccupy) {
        if (productQuotaConfigService == null || quota == null || quota.getQuotaType() == null) {
            return null;
        }
        ProductQuotaConfigDTO cfg = productQuotaConfigService.getByCode(quota.getQuotaType());
        if (cfg == null) {
            return null;
        }
        if ("INACTIVE".equals(cfg.getStatus())) {
            return "产品额度配置已停用: " + cfg.getProductName();
        }
        if (isPreOccupy && Boolean.FALSE.equals(cfg.getAllowPreOccupy())) {
            return "该产品额度(" + cfg.getProductName() + ")配置为不允许预占";
        }
        if (amount != null && cfg.getMaxSingleRatio() != null
                && cfg.getMaxSingleRatio().compareTo(BigDecimal.ONE) < 0
                && quota.getTotalQuota() != null) {
            BigDecimal singleMax = quota.getTotalQuota().multiply(cfg.getMaxSingleRatio());
            if (amount.compareTo(singleMax) > 0) {
                String pct = cfg.getMaxSingleRatio().multiply(new BigDecimal("100")).stripTrailingZeros().toPlainString();
                return "单笔金额超过产品[" + cfg.getProductName() + "]单笔上限比例(" + pct + "%，限额 " + singleMax + ")";
            }
        }
        return null;
    }

    private BigDecimal resolveGroupQuotaRatioLimit() {
        BigDecimal defaultRatio = new BigDecimal("0.8");
        if (sysParamConfigMapper == null) {
            return defaultRatio;
        }
        try {
            SysParamConfig config = sysParamConfigMapper.selectByCode("GROUP_QUOTA_RATIO_LIMIT");
            if (config != null && config.getParamValue() != null && !config.getParamValue().isBlank()
                    && !"INACTIVE".equals(config.getStatus())) {
                return new BigDecimal(config.getParamValue().trim());
            }
        } catch (Exception e) {
            log.warn("Failed to parse GROUP_QUOTA_RATIO_LIMIT, using default 0.8", e);
        }
        return defaultRatio;
    }
}
