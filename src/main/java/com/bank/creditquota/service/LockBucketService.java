package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 多源锁桶服务（t_credit_node_lock）。
 * <p>
 * 核心语义：
 * - 按 LockSource + sourceRefNo 独立上锁/解锁（各解各的锁），覆盖全部 7 类锁源：
 *   EWS_HARD / MANUAL_RISK / COLLATERAL_BREACH / FX_REVAL_BREACH / JUDICIAL / APPROVAL_CANCEL / LIMIT_REDUCTION_LOCK
 * - 仅在节点所有活跃锁清空且未超占（nominalOccupied <= totalQuota 且未触发敞口超限）时，才将节点恢复为 ACTIVE。
 * - 支持减额超占锁死（TC-12）：调减后总额度低于已占时，计算超限金额、将可用额压至 0、状态置为 FROZEN 并写入 LIMIT_REDUCTION_LOCK。
 */
@Service
public class LockBucketService {

    private static final Logger log = LoggerFactory.getLogger(LockBucketService.class);

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_RELEASED = "RELEASED";
    public static final String DEFAULT_SCOPE = "NEW_OCCUPY";

    private final CreditNodeLockMapper nodeLockMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditLedgerTxnMapper ledgerTxnMapper;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public LockBucketService(CreditNodeLockMapper nodeLockMapper,
                             CreditQuotaMapper creditQuotaMapper,
                             @Autowired(required = false) CreditLedgerTxnMapper ledgerTxnMapper,
                             @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.nodeLockMapper = nodeLockMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.ledgerTxnMapper = ledgerTxnMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 按锁源 + 业务参考号独立上锁（幂等：同 quotaId + lockSource + sourceRefNo 已存在 ACTIVE 锁时直接返回）。
     */
    public CreditNodeLock lock(Long quotaId,
                               LockSource source,
                               String sourceRefNo,
                               String lockScope,
                               String reason,
                               String operator) {
        return lock(quotaId, source, sourceRefNo, lockScope, reason, operator, null);
    }

    /**
     * 带宽限期截止日（cure_deadline）的独立锁桶加锁重载。
     */
    public CreditNodeLock lock(Long quotaId,
                               LockSource source,
                               String sourceRefNo,
                               String lockScope,
                               String reason,
                               String operator,
                               LocalDate cureDeadline) {
        if (quotaId == null || source == null) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 和 lockSource 不能为空");
        }
        return inTx(() -> {
            CreditQuota quota = creditQuotaMapper.selectById(quotaId);
            if (quota == null) {
                throw new BusinessException(UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
            }
            List<CreditNodeLock> existing = nodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                    quotaId, source.name(), sourceRefNo);
            if (existing != null && !existing.isEmpty()) {
                return existing.get(0);
            }

            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            CreditNodeLock lock = new CreditNodeLock();
            lock.setQuotaId(quotaId);
            lock.setLockSource(source.name());
            lock.setLockScope(lockScope != null && !lockScope.isBlank() ? lockScope : DEFAULT_SCOPE);
            lock.setLockStatus(STATUS_ACTIVE);
            lock.setSourceRefNo(sourceRefNo);
            lock.setLockReason(reason != null && !reason.isBlank() ? reason : source.getLabel());
            lock.setCureDeadline(cureDeadline);
            lock.setLockedBy(operator != null && !operator.isBlank() ? operator : "SYSTEM");
            lock.setLockedTime(LocalDateTime.now());
            nodeLockMapper.insert(lock);

            if (STATUS_ACTIVE.equals(quota.getQuotaStatus())) {
                quota.setQuotaStatus("FROZEN");
                quota.setUpdatedTime(LocalDateTime.now());
                saveQuotaVersioned(quota);
            }

            appendLedger(quota, LedgerTxnType.LOCK, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(quota), sourceRefNo, operator,
                    "锁桶加锁[" + source.name() + "]: " + lock.getLockReason());
            log.info("节点锁桶加锁: quotaId={}, source={}, ref={}", quotaId, source.name(), sourceRefNo);
            return lock;
        });
    }

    /**
     * 按锁源 + 业务参考号独立解锁（各解各的锁）。
     * 仅当某节点所有活跃锁清空且未超占时恢复 ACTIVE 状态。
     *
     * @return true 表示本节点所有活跃锁已清空且未超占，已恢复 ACTIVE；false 表示仍有其他活跃锁或仍处于超占状态，保持 FROZEN。
     */
    public boolean unlock(Long quotaId,
                          LockSource source,
                          String sourceRefNo,
                          String operator,
                          String unlockReason) {
        if (quotaId == null || source == null) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 和 lockSource 不能为空");
        }
        return inTx(() -> {
            CreditQuota quota = creditQuotaMapper.selectById(quotaId);
            if (quota == null) {
                throw new BusinessException(UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
            }
            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            List<CreditNodeLock> targets = nodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                    quotaId, source.name(), sourceRefNo);
            if (targets != null && !targets.isEmpty()) {
                for (CreditNodeLock target : targets) {
                    nodeLockMapper.releaseLock(
                            target.getLockId(),
                            operator != null && !operator.isBlank() ? operator : "SYSTEM",
                            unlockReason != null && !unlockReason.isBlank() ? unlockReason : "解除锁定");
                }
            }

            int remainingActive = nodeLockMapper.countActiveByQuotaId(quotaId);
            boolean overOccupied = LedgerSupport.isOverOccupied(quota);
            boolean restored = (remainingActive == 0 && !overOccupied);

            if (restored && "FROZEN".equals(quota.getQuotaStatus())) {
                quota.setQuotaStatus(STATUS_ACTIVE);
                quota.setAvailableQuota(LedgerSupport.computeAvailableNominal(quota));
                quota.setAvailableExposure(LedgerSupport.computeAvailableExposure(quota));
                quota.setUpdatedTime(LocalDateTime.now());
                saveQuotaVersioned(quota);
            }

            appendLedger(quota, LedgerTxnType.UNLOCK, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(quota), sourceRefNo, operator,
                    "锁桶解锁[" + source.name() + "] remainingActive=" + remainingActive
                            + ", overOccupied=" + overOccupied + ", restored=" + restored);
            return restored;
        });
    }

    /**
     * 额度调减与超占锁死（TC-12）。
     * 若新总额度 < 当前已占（nominalOccupied），则：
     * - 计算 nominalOverLimitAmt = nominalOccupied - newTotalQuota
     * - 可用额投影压至 0
     * - 状态置为 FROZEN
     * - 自动挂上 LIMIT_REDUCTION_LOCK 锁桶记录（不可在未压降前恢复可用额）
     */
    public CreditQuota applyLimitReductionLock(Long quotaId,
                                               BigDecimal newTotalQuota,
                                               String sourceRefNo,
                                               String operator,
                                               String reason) {
        if (quotaId == null || newTotalQuota == null || newTotalQuota.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": 调减后总额度不能为负数");
        }
        return inTx(() -> {
            CreditQuota quota = creditQuotaMapper.selectById(quotaId);
            if (quota == null) {
                throw new BusinessException(UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
            }
            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            BigDecimal oldTotal = LedgerSupport.nz(quota.getTotalQuota());
            quota.setTotalQuota(newTotalQuota);
            // 若未单独配置敞口限额，则跟随总额度下调
            if (quota.getExposureLimitAmt() == null || quota.getExposureLimitAmt().compareTo(newTotalQuota) > 0) {
                quota.setExposureLimitAmt(newTotalQuota);
            }
            LedgerSupport.refreshDerivedFields(quota);
            quota.setAvailableQuota(LedgerSupport.computeAvailableNominal(quota));
            quota.setUpdatedTime(LocalDateTime.now());

            boolean overOccupied = LedgerSupport.isOverOccupied(quota);
            if (overOccupied) {
                quota.setAvailableQuota(BigDecimal.ZERO);
                quota.setAvailableExposure(BigDecimal.ZERO);
                quota.setQuotaStatus("FROZEN");
            }
            LedgerSupport.verifyInvariants(quota);
            saveQuotaVersioned(quota);

            if (overOccupied) {
                List<CreditNodeLock> existing = nodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                        quotaId, LockSource.LIMIT_REDUCTION_LOCK.name(), sourceRefNo);
                if (existing == null || existing.isEmpty()) {
                    CreditNodeLock lock = new CreditNodeLock();
                    lock.setQuotaId(quotaId);
                    lock.setLockSource(LockSource.LIMIT_REDUCTION_LOCK.name());
                    lock.setLockScope(DEFAULT_SCOPE);
                    lock.setLockStatus(STATUS_ACTIVE);
                    lock.setSourceRefNo(sourceRefNo);
                    lock.setLockReason(reason != null && !reason.isBlank()
                            ? reason
                            : "额度调减超占锁死: " + oldTotal + " -> " + newTotalQuota);
                    lock.setLockedBy(operator != null && !operator.isBlank() ? operator : "SYSTEM");
                    lock.setLockedTime(LocalDateTime.now());
                    nodeLockMapper.insert(lock);
                }
            }

            appendLedger(quota, LedgerTxnType.LIMIT_REDUCE, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    beforeSnap, LedgerSupport.snapshotJson(quota), sourceRefNo, operator,
                    "额度调减: " + oldTotal + " -> " + newTotalQuota + (overOccupied ? "（超占锁死）" : ""));
            return quota;
        });
    }

    public List<CreditNodeLock> listActiveLocks(Long quotaId) {
        return nodeLockMapper.selectActiveByQuotaId(quotaId);
    }

    public boolean hasActiveLocks(Long quotaId) {
        return nodeLockMapper.countActiveByQuotaId(quotaId) > 0;
    }

    private void saveQuotaVersioned(CreditQuota quota) {
        if (quota.getVersion() == null) {
            quota.setVersion(0);
        }
        int updated = creditQuotaMapper.updateByIdWithVersion(quota);
        if (updated == 0) {
            throw new BusinessException(UqmsErrorCode.B024.getCode() + ": " + UqmsErrorCode.B024.getMessage());
        }
        quota.setVersion(quota.getVersion() + 1);
    }

    private void appendLedger(CreditQuota quota,
                              LedgerTxnType txnType,
                              BigDecimal deltaNominal,
                              BigDecimal deltaMitigant,
                              BigDecimal deltaExposure,
                              String beforeSnap,
                              String afterSnap,
                              String businessRefNo,
                              String operator,
                              String remark) {
        if (ledgerTxnMapper == null) {
            return;
        }
        ledgerTxnMapper.insert(LedgerSupport.buildLedgerTxn(
                quota, null, "LOCK_BUCKET", null, businessRefNo, txnType,
                deltaNominal, deltaMitigant, deltaExposure,
                beforeSnap, afterSnap, operator, remark));
    }

    private <T> T inTx(java.util.function.Supplier<T> action) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> action.get());
        }
        return action.get();
    }
}
