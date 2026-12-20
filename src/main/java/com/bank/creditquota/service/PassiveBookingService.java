package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.function.Supplier;

/**
 * 阶段 B2 · B2-3：被动账本事件独立服务（严禁硬塞进 UnifiedCreditServiceImpl）。
 * 覆盖：
 * <ol>
 *     <li>{@code PAD_CONVERSION}（同一 business_ref_no 表外转表内）：按真实敞口差额公式
 *         {@code Δexposure = (onBalancePrincipal - retainedOrDeductedMargin) - originalOffBalanceExposure} 入账；
 *         100% CCF 同保证金下净敞口增量为 0（严禁双计）；超子限额不拒、抬高 over_limit_amt 并挂锁。</li>
 *     <li>{@code INTEREST_CAPITALIZATION}：无条件入账、超限抬高 over_limit_amt 并挂锁。</li>
 *     <li>{@code JUDICIAL} 司法扣划：被动入账、超限（或司法指令）挂 {@link LockSource#JUDICIAL} 锁；
 *         解锁须同时满足：① 恢复至限额内；② 无在效冻结令；③ Maker-Checker 双人复核通过（禁止补同额自动解锁）。</li>
 * </ol>
 */
@Service
public class PassiveBookingService {

    private static final Logger log = LoggerFactory.getLogger(PassiveBookingService.class);

    private final CreditQuotaMapper creditQuotaMapper;
    private final LockBucketService lockBucketService;
    private final CreditLedgerTxnMapper creditLedgerTxnMapper;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public PassiveBookingService(CreditQuotaMapper creditQuotaMapper,
                                 LockBucketService lockBucketService,
                                 @Autowired(required = false) CreditLedgerTxnMapper creditLedgerTxnMapper,
                                 @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.lockBucketService = lockBucketService;
        this.creditLedgerTxnMapper = creditLedgerTxnMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 表外转表内垫款转换（PAD_CONVERSION）。
     * <p>
     * 敞口差额公式：
     * {@code deltaExposure = (onBalancePrincipal - retainedOrDeductedMargin) - originalOffBalanceExposure}
     * 当 CCF=100% 且保证金不变时，{@code deltaExposure == 0}，严禁双计。
     */
    public PassiveBookingResult bookPadConversion(Long quotaId,
                                                  String businessRefNo,
                                                  BigDecimal onBalancePrincipal,
                                                  BigDecimal retainedOrDeductedMargin,
                                                  BigDecimal originalOffBalanceExposure,
                                                  String operator,
                                                  String remark) {
        if (quotaId == null || businessRefNo == null || businessRefNo.isBlank()) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 与 businessRefNo 不能为空");
        }
        BigDecimal principal = LedgerSupport.nz(onBalancePrincipal);
        BigDecimal margin = LedgerSupport.nz(retainedOrDeductedMargin);
        BigDecimal origOffExp = LedgerSupport.nz(originalOffBalanceExposure);
        if (principal.compareTo(BigDecimal.ZERO) < 0 || margin.compareTo(BigDecimal.ZERO) < 0 || origOffExp.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": 垫款转换金额不能为负数");
        }

        // 真实敞口差额（100% CCF 同保证金下 deltaExposure == 0）
        BigDecimal newOnBalanceExposure = principal.subtract(margin).max(BigDecimal.ZERO);
        BigDecimal deltaExposure = newOnBalanceExposure.subtract(origOffExp);

        return inTx(() -> {
            CreditQuota quota = loadQuotaOrThrow(quotaId);
            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            BigDecimal nextConfExp = LedgerSupport.nz(quota.getConfirmedExposure()).add(deltaExposure).max(BigDecimal.ZERO);
            // 名义余额以当前实占为基数，仅当敞口净增 > 0 时同步抬高名义（保证金抵扣场景不双计已存在本金）
            BigDecimal deltaNominal = deltaExposure.compareTo(BigDecimal.ZERO) > 0 ? deltaExposure : BigDecimal.ZERO;
            BigDecimal nextConfNom = LedgerSupport.nz(quota.getConfirmedNominal()).add(deltaNominal);

            quota.setConfirmedNominal(nextConfNom);
            quota.setConfirmedExposure(nextConfExp);
            quota.setUsedQuota(nextConfNom);
            LedgerSupport.refreshDerivedFields(quota);
            if (LedgerSupport.isOverOccupied(quota)) {
                quota.setAvailableQuota(BigDecimal.ZERO);
                quota.setAvailableExposure(BigDecimal.ZERO);
            } else {
                quota.setAvailableQuota(LedgerSupport.computeAvailableNominal(quota));
            }
            quota.setUpdatedTime(LocalDateTime.now());
            saveQuotaVersioned(quota);

            boolean overLimit = LedgerSupport.isOverOccupied(quota);
            if (overLimit) {
                lockBucketService.lock(quotaId, LockSource.MANUAL_RISK, businessRefNo,
                        "NEW_OCCUPY", "垫款转表内被动超限: ref=" + businessRefNo, operator);
            }

            appendLedger(quota, LedgerTxnType.PAD_CONVERSION, deltaNominal, BigDecimal.ZERO, deltaExposure,
                    beforeSnap, LedgerSupport.snapshotJson(quota), businessRefNo, operator,
                    remark != null && !remark.isBlank() ? remark : "表外转表内垫款转换（零双计差额入账）");

            log.info("PAD_CONVERSION 入账完成: quotaId={}, ref={}, deltaExposure={}, overLimit={}",
                    quotaId, businessRefNo, deltaExposure, overLimit);
            return new PassiveBookingResult(quota, deltaNominal, deltaExposure, overLimit, overLimit ? LockSource.MANUAL_RISK : null);
        });
    }

    /**
     * 利息资本化（INTEREST_CAPITALIZATION）：无条件被动入账，超限抬高 over_limit_amt 并挂锁。
     */
    public PassiveBookingResult bookInterestCapitalization(Long quotaId,
                                                           String businessRefNo,
                                                           BigDecimal interestAmount,
                                                           String operator,
                                                           String remark) {
        if (quotaId == null || interestAmount == null || interestAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 必填且利息资本化金额必须大于 0");
        }
        return inTx(() -> {
            CreditQuota quota = loadQuotaOrThrow(quotaId);
            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            BigDecimal nextConfNom = LedgerSupport.nz(quota.getConfirmedNominal()).add(interestAmount);
            BigDecimal nextConfExp = LedgerSupport.nz(quota.getConfirmedExposure()).add(interestAmount);
            quota.setConfirmedNominal(nextConfNom);
            quota.setConfirmedExposure(nextConfExp);
            quota.setUsedQuota(nextConfNom);
            LedgerSupport.refreshDerivedFields(quota);
            if (LedgerSupport.isOverOccupied(quota)) {
                quota.setAvailableQuota(BigDecimal.ZERO);
                quota.setAvailableExposure(BigDecimal.ZERO);
            } else {
                quota.setAvailableQuota(LedgerSupport.computeAvailableNominal(quota));
            }
            quota.setUpdatedTime(LocalDateTime.now());
            saveQuotaVersioned(quota);

            boolean overLimit = LedgerSupport.isOverOccupied(quota);
            if (overLimit) {
                lockBucketService.lock(quotaId, LockSource.MANUAL_RISK, businessRefNo,
                        "NEW_OCCUPY", "利息资本化被动超限: amt=" + interestAmount, operator);
            }

            appendLedger(quota, LedgerTxnType.INTEREST_CAPITALIZATION, interestAmount, BigDecimal.ZERO, interestAmount,
                    beforeSnap, LedgerSupport.snapshotJson(quota), businessRefNo, operator,
                    remark != null && !remark.isBlank() ? remark : "利息资本化无条件被动入账");

            return new PassiveBookingResult(quota, interestAmount, interestAmount, overLimit, overLimit ? LockSource.MANUAL_RISK : null);
        });
    }

    /**
     * 司法扣划（JUDICIAL）：被动入账，超限挂 {@link LockSource#JUDICIAL} 硬锁（scope=ALL_OUTFLOW）。
     */
    public PassiveBookingResult bookJudicialDeduction(Long quotaId,
                                                      String businessRefNo,
                                                      BigDecimal deductAmount,
                                                      String operator,
                                                      String remark) {
        if (quotaId == null || deductAmount == null || deductAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 必填且司法扣划金额必须大于 0");
        }
        return inTx(() -> {
            CreditQuota quota = loadQuotaOrThrow(quotaId);
            LedgerSupport.ensureLedgerInitialized(quota);
            String beforeSnap = LedgerSupport.snapshotJson(quota);

            BigDecimal nextConfNom = LedgerSupport.nz(quota.getConfirmedNominal()).add(deductAmount);
            BigDecimal nextConfExp = LedgerSupport.nz(quota.getConfirmedExposure()).add(deductAmount);
            quota.setConfirmedNominal(nextConfNom);
            quota.setConfirmedExposure(nextConfExp);
            quota.setUsedQuota(nextConfNom);
            LedgerSupport.refreshDerivedFields(quota);
            if (LedgerSupport.isOverOccupied(quota)) {
                quota.setAvailableQuota(BigDecimal.ZERO);
                quota.setAvailableExposure(BigDecimal.ZERO);
            } else {
                quota.setAvailableQuota(LedgerSupport.computeAvailableNominal(quota));
            }
            quota.setUpdatedTime(LocalDateTime.now());
            saveQuotaVersioned(quota);

            boolean overLimit = LedgerSupport.isOverOccupied(quota);
            if (overLimit) {
                lockBucketService.lock(quotaId, LockSource.JUDICIAL, businessRefNo,
                        "ALL_OUTFLOW", "司法扣划被动超限挂锁: amt=" + deductAmount, operator);
            }

            appendLedger(quota, LedgerTxnType.JUDICIAL_DEDUCTION, deductAmount, BigDecimal.ZERO, deductAmount,
                    beforeSnap, LedgerSupport.snapshotJson(quota), businessRefNo, operator,
                    remark != null && !remark.isBlank() ? remark : "司法扣划被动入账");

            return new PassiveBookingResult(quota, deductAmount, deductAmount, overLimit, overLimit ? LockSource.JUDICIAL : null);
        });
    }

    /**
     * 司法锁严格解锁（禁止补回同额后自动解锁！）：
     * 必须同时满足：
     * 1) 额度已恢复至限额内（!isOverOccupied）；
     * 2) 确认无在效司法冻结令（freezeOrderCleared == true）；
     * 3) 完成 Maker-Checker 双人复核（makerId、checkerId 非空且互异，且 checkerApproved == true）。
     */
    public boolean unlockJudicialStrict(Long quotaId,
                                        String sourceRefNo,
                                        boolean freezeOrderCleared,
                                        String makerId,
                                        String checkerId,
                                        boolean checkerApproved,
                                        String unlockReason) {
        if (quotaId == null) {
            throw new BusinessException(UqmsErrorCode.B001.getCode() + ": quotaId 不能为空");
        }
        CreditQuota quota = loadQuotaOrThrow(quotaId);
        LedgerSupport.ensureLedgerInitialized(quota);
        if (LedgerSupport.isOverOccupied(quota)) {
            throw new BusinessException(UqmsErrorCode.B008.getCode() + ": 额度仍处于超限状态，禁止解除司法锁");
        }
        if (!freezeOrderCleared) {
            throw new BusinessException(UqmsErrorCode.B008.getCode() + ": 仍存在在效司法冻结令，严禁补同额自动解锁");
        }
        if (makerId == null || makerId.isBlank()
                || checkerId == null || checkerId.isBlank()
                || makerId.trim().equalsIgnoreCase(checkerId.trim())
                || !checkerApproved) {
            throw new BusinessException(UqmsErrorCode.B008.getCode() + ": 司法锁解锁必须走 Maker-Checker 双人复核且复核通过");
        }
        return lockBucketService.unlock(quotaId, LockSource.JUDICIAL, sourceRefNo,
                checkerId.trim(),
                unlockReason != null && !unlockReason.isBlank() ? unlockReason : "司法冻结令解除并经双人复核解锁");
    }

    private CreditQuota loadQuotaOrThrow(Long quotaId) {
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        if (quota == null) {
            throw new BusinessException(UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
        }
        return quota;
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
        if (creditLedgerTxnMapper == null) {
            return;
        }
        creditLedgerTxnMapper.insert(LedgerSupport.buildLedgerTxn(
                quota, null, "PASSIVE_BOOKING", null, businessRefNo, txnType,
                deltaNominal, deltaMitigant, deltaExposure,
                beforeSnap, afterSnap, operator, remark));
    }

    private <T> T inTx(Supplier<T> action) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> action.get());
        }
        return action.get();
    }

    public record PassiveBookingResult(CreditQuota quota,
                                       BigDecimal deltaNominal,
                                       BigDecimal deltaExposure,
                                       boolean overLimit,
                                       LockSource appliedLockSource) {
    }
}
