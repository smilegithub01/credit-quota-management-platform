package com.bank.creditquota.service.impl;

import com.bank.creditquota.dto.GroupMemberQuotaDTO;
import com.bank.creditquota.dto.QuotaHierarchyDTO;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.dto.QuotaHierarchyNodeDTO;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.entity.*;
import com.bank.creditquota.mapper.*;
import com.bank.creditquota.service.ProductQuotaConfigService;
import com.bank.creditquota.service.UnifiedCreditService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@Transactional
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
        CreditQuota creditQuota = resolveTargetQuota(request);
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
        RLock lock = null;
        List<RLock> ancestorLocks = new java.util.ArrayList<>();
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_occupy", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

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

            // 检查可用额度
            if (creditQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("额度不足");
                return response;
            }

            // 产品额度配置化规则校验（产品启用状态 & 单笔上限比例）
            String productOccError = validateProductQuotaRule(creditQuota, request.getAmount(), false);
            if (productOccError != null) {
                response.setSuccess(false);
                response.setMessage(productOccError);
                return response;
            }

            // 多层管控：校验祖先链状态/有效期及共享上限可用额度
            List<CreditQuota> sharedAncestors = java.util.Collections.emptyList();
            if (creditQuota.getParentQuotaId() != null) {
                String ancestorError = validateAncestors(creditQuota, request.getAmount(), true);
                if (ancestorError != null) {
                    response.setSuccess(false);
                    response.setMessage(ancestorError);
                    return response;
                }
                sharedAncestors = getSharedCeilingAncestorsToCascade(creditQuota);
                for (CreditQuota ancestor : sortByQuotaId(sharedAncestors)) {
                    RLock aLock = redissonClient.getLock(buildQuotaIdLockKey(ancestor.getQuotaId()));
                    aLock.lock(30, TimeUnit.SECONDS);
                    ancestorLocks.add(aLock);
                }
            }

            // 更新当前额度
            BigDecimal newUsedQuota = creditQuota.getUsedQuota().add(request.getAmount());
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().subtract(request.getAmount());

            creditQuota.setUsedQuota(newUsedQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("OCCUPY");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().add(request.getAmount()));
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度占用"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联扣减共享上限祖先额度
            for (CreditQuota ancestor : sharedAncestors) {
                BigDecimal beforeAvail = ancestor.getAvailableQuota();
                BigDecimal afterAvail = beforeAvail.subtract(request.getAmount());
                ancestor.setUsedQuota(ancestor.getUsedQuota().add(request.getAmount()));
                ancestor.setAvailableQuota(afterAvail);
                ancestor.setUpdatedTime(LocalDateTime.now());
                creditQuotaMapper.updateById(ancestor);

                QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                ancestorDetail.setQuotaId(ancestor.getQuotaId());
                ancestorDetail.setCustomerId(ancestor.getCustomerId());
                ancestorDetail.setTransactionType("OCCUPY");
                ancestorDetail.setBusinessRefNo(request.getReferenceId());
                ancestorDetail.setTransactionAmount(request.getAmount());
                ancestorDetail.setBeforeBalance(beforeAvail);
                ancestorDetail.setAfterBalance(afterAvail);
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

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度占用失败: " + e.getMessage());
        } finally {
            for (int i = ancestorLocks.size() - 1; i >= 0; i--) {
                RLock aLock = ancestorLocks.get(i);
                if (aLock != null && aLock.isHeldByCurrentThread()) {
                    aLock.unlock();
                }
            }
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO releaseQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_release", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 更新额度
            BigDecimal newUsedQuota = creditQuota.getUsedQuota().subtract(request.getAmount());
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().add(request.getAmount());

            if (newUsedQuota.compareTo(BigDecimal.ZERO) < 0) {
                response.setSuccess(false);
                response.setMessage("释放额度超过已用额度");
                return response;
            }

            creditQuota.setUsedQuota(newUsedQuota);
            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("RELEASE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().subtract(request.getAmount()));
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度释放"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联释放共享上限祖先额度
            if (creditQuota.getParentQuotaId() != null) {
                for (CreditQuota ancestor : getSharedCeilingAncestorsToCascade(creditQuota)) {
                    BigDecimal releaseAmt = ancestor.getUsedQuota().compareTo(request.getAmount()) >= 0
                        ? request.getAmount() : ancestor.getUsedQuota();
                    if (releaseAmt.compareTo(BigDecimal.ZERO) > 0) {
                        BigDecimal beforeAvail = ancestor.getAvailableQuota();
                        BigDecimal afterAvail = beforeAvail.add(releaseAmt);
                        ancestor.setUsedQuota(ancestor.getUsedQuota().subtract(releaseAmt));
                        ancestor.setAvailableQuota(afterAvail);
                        ancestor.setUpdatedTime(LocalDateTime.now());
                        creditQuotaMapper.updateById(ancestor);

                        QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                        ancestorDetail.setQuotaId(ancestor.getQuotaId());
                        ancestorDetail.setCustomerId(ancestor.getCustomerId());
                        ancestorDetail.setTransactionType("RELEASE");
                        ancestorDetail.setBusinessRefNo(request.getReferenceId());
                        ancestorDetail.setTransactionAmount(releaseAmt);
                        ancestorDetail.setBeforeBalance(beforeAvail);
                        ancestorDetail.setAfterBalance(afterAvail);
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
            response.setMessage("额度释放成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度释放失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO preOccupyQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_preoccupy", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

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

            // 检查可用额度
            if (creditQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("额度不足");
                return response;
            }

            // 产品额度配置化规则校验（是否允许预占 & 单笔上限比例）
            String productPreError = validateProductQuotaRule(creditQuota, request.getAmount(), true);
            if (productPreError != null) {
                response.setSuccess(false);
                response.setMessage(productPreError);
                return response;
            }

            // 多层管控：校验祖先链
            List<CreditQuota> sharedAncestors = java.util.Collections.emptyList();
            if (creditQuota.getParentQuotaId() != null) {
                String ancestorError = validateAncestors(creditQuota, request.getAmount(), true);
                if (ancestorError != null) {
                    response.setSuccess(false);
                    response.setMessage(ancestorError);
                    return response;
                }
                sharedAncestors = getSharedCeilingAncestorsToCascade(creditQuota);
            }

            // 更新额度（仅更新可用额度与冻结额度，不更新已用额度）
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().subtract(request.getAmount());
            BigDecimal newFrozenQuota = creditQuota.getFrozenQuota().add(request.getAmount());

            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("PRE_OCCUPY");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().add(request.getAmount()));
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度预占"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联预占共享上限祖先额度
            for (CreditQuota ancestor : sharedAncestors) {
                BigDecimal beforeAvail = ancestor.getAvailableQuota();
                BigDecimal afterAvail = beforeAvail.subtract(request.getAmount());
                ancestor.setAvailableQuota(afterAvail);
                ancestor.setFrozenQuota(ancestor.getFrozenQuota().add(request.getAmount()));
                ancestor.setUpdatedTime(LocalDateTime.now());
                creditQuotaMapper.updateById(ancestor);

                QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                ancestorDetail.setQuotaId(ancestor.getQuotaId());
                ancestorDetail.setCustomerId(ancestor.getCustomerId());
                ancestorDetail.setTransactionType("PRE_OCCUPY");
                ancestorDetail.setBusinessRefNo(request.getReferenceId());
                ancestorDetail.setTransactionAmount(request.getAmount());
                ancestorDetail.setBeforeBalance(beforeAvail);
                ancestorDetail.setAfterBalance(afterAvail);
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

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度预占失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO cancelPreOccupiedQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_cancel_preoccupy", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 检查冻结额度是否足够解冻
            if (creditQuota.getFrozenQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("冻结额度不足，无法取消预占");
                return response;
            }

            // 更新额度（将冻结额度转回可用额度）
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().add(request.getAmount());
            BigDecimal newFrozenQuota = creditQuota.getFrozenQuota().subtract(request.getAmount());

            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("CANCEL_PRE_OCCUPY");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().subtract(request.getAmount()));
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "取消额度预占"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            // 级联取消共享上限祖先预占
            if (creditQuota.getParentQuotaId() != null) {
                for (CreditQuota ancestor : getSharedCeilingAncestorsToCascade(creditQuota)) {
                    BigDecimal cancelAmt = ancestor.getFrozenQuota().compareTo(request.getAmount()) >= 0
                        ? request.getAmount() : ancestor.getFrozenQuota();
                    if (cancelAmt.compareTo(BigDecimal.ZERO) > 0) {
                        BigDecimal beforeAvail = ancestor.getAvailableQuota();
                        BigDecimal afterAvail = beforeAvail.add(cancelAmt);
                        ancestor.setAvailableQuota(afterAvail);
                        ancestor.setFrozenQuota(ancestor.getFrozenQuota().subtract(cancelAmt));
                        ancestor.setUpdatedTime(LocalDateTime.now());
                        creditQuotaMapper.updateById(ancestor);

                        QuotaUsageDetail ancestorDetail = new QuotaUsageDetail();
                        ancestorDetail.setQuotaId(ancestor.getQuotaId());
                        ancestorDetail.setCustomerId(ancestor.getCustomerId());
                        ancestorDetail.setTransactionType("CANCEL_PRE_OCCUPY");
                        ancestorDetail.setBusinessRefNo(request.getReferenceId());
                        ancestorDetail.setTransactionAmount(cancelAmt);
                        ancestorDetail.setBeforeBalance(beforeAvail);
                        ancestorDetail.setAfterBalance(afterAvail);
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

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("取消额度预占失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO freezeQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_freeze", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 检查可用额度是否足够冻结
            if (creditQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("可用额度不足，无法冻结");
                return response;
            }

            // 更新额度
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().subtract(request.getAmount());
            BigDecimal newFrozenQuota = creditQuota.getFrozenQuota().add(request.getAmount());

            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("FREEZE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().add(request.getAmount())); // 冻结前的可用额度
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度冻结"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            response.setCustomerId(creditQuota.getCustomerId());
            response.setQuotaType(creditQuota.getQuotaType());
            response.setTotalAmount(creditQuota.getTotalQuota());
            response.setUsedAmount(creditQuota.getUsedQuota());
            response.setAvailableAmount(creditQuota.getAvailableQuota());
            response.setFrozenAmount(creditQuota.getFrozenQuota());
            response.setStatus(creditQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("额度冻结成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度冻结失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO unfreezeQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_unfreeze", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 检查冻结额度是否足够解冻
            if (creditQuota.getFrozenQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("冻结额度不足，无法解冻");
                return response;
            }

            // 更新额度
            BigDecimal newAvailableQuota = creditQuota.getAvailableQuota().add(request.getAmount());
            BigDecimal newFrozenQuota = creditQuota.getFrozenQuota().subtract(request.getAmount());

            creditQuota.setAvailableQuota(newAvailableQuota);
            creditQuota.setFrozenQuota(newFrozenQuota);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录额度使用明细
            QuotaUsageDetail quotaUsageDetail = new QuotaUsageDetail();
            quotaUsageDetail.setQuotaId(creditQuota.getQuotaId());
            quotaUsageDetail.setCustomerId(creditQuota.getCustomerId());
            quotaUsageDetail.setTransactionType("UNFREEZE");
            quotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            quotaUsageDetail.setTransactionAmount(request.getAmount());
            quotaUsageDetail.setBeforeBalance(creditQuota.getAvailableQuota().subtract(request.getAmount())); // 解冻前的可用额度
            quotaUsageDetail.setAfterBalance(newAvailableQuota);
            quotaUsageDetail.setBusinessType(resolveBusinessType(request));
            quotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            quotaUsageDetail.setOperator(request.getReferenceId());
            quotaUsageDetail.setRemark(resolveRemark(request, "额度解冻"));
            quotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(quotaUsageDetail);

            response.setCustomerId(creditQuota.getCustomerId());
            response.setQuotaType(creditQuota.getQuotaType());
            response.setTotalAmount(creditQuota.getTotalQuota());
            response.setUsedAmount(creditQuota.getUsedQuota());
            response.setAvailableAmount(creditQuota.getAvailableQuota());
            response.setFrozenAmount(creditQuota.getFrozenQuota());
            response.setStatus(creditQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("额度解冻成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度解冻失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO enableQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_enable", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 启用额度
            creditQuota.setQuotaStatus("ACTIVE");
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录启用流水，确保启停操作在业务明细中可追溯
            recordQuotaUsageDetail(buildStatusDetail(request, creditQuota, "ENABLE", "额度启用"));

            response.setCustomerId(creditQuota.getCustomerId());
            response.setQuotaType(creditQuota.getQuotaType());
            response.setTotalAmount(creditQuota.getTotalQuota());
            response.setUsedAmount(creditQuota.getUsedQuota());
            response.setAvailableAmount(creditQuota.getAvailableQuota());
            response.setFrozenAmount(creditQuota.getFrozenQuota());
            response.setStatus(creditQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("额度启用成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度启用失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO disableQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_disable", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 停用额度
            creditQuota.setQuotaStatus("INACTIVE");
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            // 记录停用流水，确保启停操作在业务明细中可追溯
            recordQuotaUsageDetail(buildStatusDetail(request, creditQuota, "DISABLE", "额度停用"));

            // 级联停用下级子额度
            cascadeDisableChildren(creditQuota.getQuotaId(), request, new java.util.HashSet<>());

            response.setCustomerId(creditQuota.getCustomerId());
            response.setQuotaType(creditQuota.getQuotaType());
            response.setTotalAmount(creditQuota.getTotalQuota());
            response.setUsedAmount(creditQuota.getUsedQuota());
            response.setAvailableAmount(creditQuota.getAvailableQuota());
            response.setFrozenAmount(creditQuota.getFrozenQuota());
            response.setStatus(creditQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("额度停用成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度停用失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO adjustQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_adjust", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            CreditQuota creditQuota = resolveTargetQuota(request);

            if (creditQuota == null) {
                response.setSuccess(false);
                response.setMessage("客户额度记录不存在");
                return response;
            }

            // 调整额度
            BigDecimal oldTotal = creditQuota.getTotalQuota();
            BigDecimal newTotal = oldTotal.add(request.getAmount());
            BigDecimal oldAvailable = creditQuota.getAvailableQuota();
            BigDecimal newAvailable = oldAvailable.add(request.getAmount());

            if (newTotal.compareTo(BigDecimal.ZERO) < 0) {
                response.setSuccess(false);
                response.setMessage("调整后总额度不能小于0");
                return response;
            }

            BigDecimal used = creditQuota.getUsedQuota() != null ? creditQuota.getUsedQuota() : BigDecimal.ZERO;
            BigDecimal frozen = creditQuota.getFrozenQuota() != null ? creditQuota.getFrozenQuota() : BigDecimal.ZERO;
            if (newTotal.compareTo(used.add(frozen)) < 0) {
                response.setSuccess(false);
                response.setMessage("调整后总额度不能小于已用与冻结额度之和");
                return response;
            }

            // 父子额度边界校验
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

            creditQuota.setTotalQuota(newTotal);
            creditQuota.setAvailableQuota(newAvailable);
            creditQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(creditQuota);

            if (preAllocated && parentQuota != null && request.getAmount().compareTo(BigDecimal.ZERO) != 0) {
                parentQuota.setUsedQuota(parentQuota.getUsedQuota().add(request.getAmount()));
                parentQuota.setAvailableQuota(parentQuota.getAvailableQuota().subtract(request.getAmount()));
                parentQuota.setUpdatedTime(LocalDateTime.now());
                creditQuotaMapper.updateById(parentQuota);
            }

            // 记录额度使用明细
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

            response.setCustomerId(creditQuota.getCustomerId());
            response.setQuotaType(creditQuota.getQuotaType());
            response.setTotalAmount(creditQuota.getTotalQuota());
            response.setUsedAmount(creditQuota.getUsedQuota());
            response.setAvailableAmount(creditQuota.getAvailableQuota());
            response.setFrozenAmount(creditQuota.getFrozenQuota());
            response.setStatus(creditQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("额度调整成功");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("额度调整失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
    }

    @Override
    public QuotaResponseDTO distributeGroupQuota(QuotaRequestDTO request) {
        RLock lock = null;
        QuotaResponseDTO response = new QuotaResponseDTO();
        try {
            String lockKey = buildLockKey("quota_distribute_group", request);
            lock = redissonClient.getLock(lockKey);
            lock.lock(30, TimeUnit.SECONDS);

            // 查找集团额度（优先按 quotaId 定位）
            CreditQuota groupQuota = resolveTargetQuota(request);

            if (groupQuota == null) {
                response.setSuccess(false);
                response.setMessage("集团额度记录不存在");
                return response;
            }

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

            // 校验集团成员关系（若已配置集团关系则强制校验成员有效性）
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

            // 校验单户分配比例上限 (GROUP_QUOTA_RATIO_LIMIT，默认 0.8)
            BigDecimal ratioLimit = resolveGroupQuotaRatioLimit();
            if (ratioLimit.compareTo(BigDecimal.ZERO) > 0 && groupQuota.getTotalQuota() != null) {
                BigDecimal existingForTarget = BigDecimal.ZERO;
                List<CreditQuota> existingChildren = creditQuotaMapper.selectByParentQuotaId(groupQuota.getQuotaId());
                if (existingChildren != null) {
                    for (CreditQuota child : existingChildren) {
                        if (targetCustomerId.equals(child.getCustomerId()) && !"INACTIVE".equals(child.getQuotaStatus())) {
                            existingForTarget = existingForTarget.add(child.getTotalQuota() != null ? child.getTotalQuota() : BigDecimal.ZERO);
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

            // 检查集团是否有足够的额度可供分配
            if (groupQuota.getAvailableQuota().compareTo(request.getAmount()) < 0) {
                response.setSuccess(false);
                response.setMessage("集团可用额度不足，无法分配");
                return response;
            }

            // 更新集团额度
            BigDecimal newGroupUsedQuota = groupQuota.getUsedQuota().add(request.getAmount());
            BigDecimal newGroupAvailableQuota = groupQuota.getAvailableQuota().subtract(request.getAmount());

            groupQuota.setUsedQuota(newGroupUsedQuota);
            groupQuota.setAvailableQuota(newGroupAvailableQuota);
            groupQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.updateById(groupQuota);

            // 记录集团额度使用明细
            QuotaUsageDetail groupQuotaUsageDetail = new QuotaUsageDetail();
            groupQuotaUsageDetail.setQuotaId(groupQuota.getQuotaId());
            groupQuotaUsageDetail.setCustomerId(groupQuota.getCustomerId());
            groupQuotaUsageDetail.setTransactionType("OCCUPY");
            groupQuotaUsageDetail.setBusinessRefNo(request.getReferenceId());
            groupQuotaUsageDetail.setTransactionAmount(request.getAmount());
            groupQuotaUsageDetail.setBeforeBalance(groupQuota.getAvailableQuota().add(request.getAmount()));
            groupQuotaUsageDetail.setAfterBalance(newGroupAvailableQuota);
            groupQuotaUsageDetail.setBusinessType("GROUP_QUOTA_DISTRIBUTE");
            groupQuotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            groupQuotaUsageDetail.setOperator(request.getReferenceId());
            groupQuotaUsageDetail.setRemark("集团额度分配-占用集团额度");
            groupQuotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(groupQuotaUsageDetail);

            // 创建子客户额度记录
            CreditQuota subQuota = new CreditQuota();
            subQuota.setCustomerId(request.getReferenceId()); // 分配的目标客户ID
            subQuota.setQuotaType(request.getQuotaType());
            subQuota.setTotalQuota(request.getAmount());
            subQuota.setUsedQuota(BigDecimal.ZERO);
            subQuota.setAvailableQuota(request.getAmount()); // 新分配的额度全部可用
            subQuota.setFrozenQuota(BigDecimal.ZERO);
            subQuota.setCurrency(groupQuota.getCurrency());
            subQuota.setQuotaLevel("PRODUCT"); // 子额度层级
            subQuota.setParentQuotaId(groupQuota.getQuotaId()); // 关联父额度
            subQuota.setEffectiveDate(LocalDateTime.now());
            subQuota.setExpireDate(groupQuota.getExpireDate()); // 继承父额度有效期
            subQuota.setQuotaStatus("ACTIVE"); // 启用状态
            subQuota.setGuaranteeInfo(groupQuota.getGuaranteeInfo()); // 继承担保信息
            subQuota.setCreatedBy(request.getReferenceId());
            subQuota.setCreatedTime(LocalDateTime.now());
            subQuota.setUpdatedTime(LocalDateTime.now());

            creditQuotaMapper.insert(subQuota);

            // 记录子客户额度使用明细
            QuotaUsageDetail subQuotaUsageDetail = new QuotaUsageDetail();
            subQuotaUsageDetail.setQuotaId(subQuota.getQuotaId());
            subQuotaUsageDetail.setCustomerId(subQuota.getCustomerId());
            subQuotaUsageDetail.setTransactionType("OCCUPY");
            subQuotaUsageDetail.setBusinessRefNo(request.getReferenceId() + "-SUB");
            subQuotaUsageDetail.setTransactionAmount(BigDecimal.ZERO); // 初始分配不占用额度
            subQuotaUsageDetail.setBeforeBalance(subQuota.getAvailableQuota());
            subQuotaUsageDetail.setAfterBalance(subQuota.getAvailableQuota());
            subQuotaUsageDetail.setBusinessType("GROUP_QUOTA_DISTRIBUTE");
            subQuotaUsageDetail.setBusinessSystem(resolveBusinessSystem(request));
            subQuotaUsageDetail.setOperator(request.getReferenceId());
            subQuotaUsageDetail.setRemark("集团额度分配-子客户额度创建");
            subQuotaUsageDetail.setCreatedBy(resolveCreatedBy(request));
            recordQuotaUsageDetail(subQuotaUsageDetail);

            response.setQuotaId(groupQuota.getQuotaId());
            response.setCustomerId(groupQuota.getCustomerId());
            response.setQuotaType(groupQuota.getQuotaType());
            response.setTotalAmount(groupQuota.getTotalQuota());
            response.setUsedAmount(groupQuota.getUsedQuota());
            response.setAvailableAmount(groupQuota.getAvailableQuota());
            response.setFrozenAmount(groupQuota.getFrozenQuota());
            response.setStatus(groupQuota.getQuotaStatus());
            response.setSuccess(true);
            response.setMessage("集团额度成功分配给子客户");

        } catch (Exception e) {
            response.setSuccess(false);
            markRollbackOnly();
            response.setMessage("集团额度分配失败: " + e.getMessage());
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
        return response;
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

    /** 指标值是否超过阈值（阈值未配置时不判定） */
    private boolean isExceeded(RiskMonitoringIndex index) {
        return index.getIndexValue() != null && index.getThresholdValue() != null
            && index.getIndexValue().compareTo(index.getThresholdValue()) > 0;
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
        CreditQuota quota = resolveTargetQuota(request);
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

    private CreditQuota resolveTargetQuota(QuotaRequestDTO request) {
        if (request.getQuotaId() != null) {
            CreditQuota byId = creditQuotaMapper.selectById(request.getQuotaId());
            if (byId != null) {
                return byId;
            }
        }
        return creditQuotaMapper.selectByCustomerIdAndQuotaType(
            request.getCustomerId(), request.getQuotaType());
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
