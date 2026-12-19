package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.RevolvingType;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 四元账本公共工具：口径投影、不可变快照序列化、六大不变量校验与流水构造。
 */
public final class LedgerSupport {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private LedgerSupport() {
    }

    public static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    public static boolean isNonRevolving(CreditQuota quota) {
        return quota != null && RevolvingType.NON_REVOLVING.name().equalsIgnoreCase(quota.getRevolvingType());
    }

    public static BigDecimal effectiveExposureLimit(CreditQuota quota) {
        if (quota == null) {
            return BigDecimal.ZERO;
        }
        return quota.getExposureLimitAmt() != null ? quota.getExposureLimitAmt() : nz(quota.getTotalQuota());
    }

    /**
     * 补齐尚未初始化的四元账本列（兼容历史老数据行，避免 null 导致计算异常）。
     */
    public static void ensureLedgerInitialized(CreditQuota quota) {
        if (quota == null) {
            return;
        }
        if (quota.getRevolvingType() == null || quota.getRevolvingType().isBlank()) {
            quota.setRevolvingType(RevolvingType.REVOLVING.name());
        }
        BigDecimal used = nz(quota.getUsedQuota());
        BigDecimal frozen = nz(quota.getFrozenQuota());
        if (quota.getPreOccupiedNominal() == null) {
            quota.setPreOccupiedNominal(frozen);
        }
        if (quota.getConfirmedNominal() == null) {
            quota.setConfirmedNominal(used);
        }
        if (quota.getNominalOccupied() == null) {
            quota.setNominalOccupied(nz(quota.getPreOccupiedNominal()).add(nz(quota.getConfirmedNominal())));
        }
        if (quota.getMitigantDeducted() == null) {
            quota.setMitigantDeducted(BigDecimal.ZERO);
        }
        if (quota.getExcessMitigantAmt() == null) {
            quota.setExcessMitigantAmt(BigDecimal.ZERO);
        }
        if (quota.getPreOccupiedExposure() == null) {
            quota.setPreOccupiedExposure(nz(quota.getPreOccupiedNominal()));
        }
        if (quota.getConfirmedExposure() == null) {
            quota.setConfirmedExposure(nz(quota.getConfirmedNominal()));
        }
        if (quota.getExposureOccupied() == null) {
            quota.setExposureOccupied(nz(quota.getPreOccupiedExposure()).add(nz(quota.getConfirmedExposure())));
        }
        if (quota.getCumulativeDrawnNominal() == null) {
            quota.setCumulativeDrawnNominal(nz(quota.getConfirmedNominal()));
        }
        if (quota.getCumulativeDrawnExposure() == null) {
            quota.setCumulativeDrawnExposure(nz(quota.getConfirmedExposure()));
        }
        if (quota.getOverLimitAmt() == null) {
            quota.setOverLimitAmt(BigDecimal.ZERO);
        }
        if (quota.getNominalOverLimitAmt() == null) {
            quota.setNominalOverLimitAmt(BigDecimal.ZERO);
        }
        if (quota.getAvailableExposure() == null) {
            quota.setAvailableExposure(computeAvailableExposure(quota));
        }
        if (quota.getVersion() == null) {
            quota.setVersion(0);
        }
    }

    /**
     * 按循环/非循环规则计算可用敞口额度（最低为 0）。
     */
    public static BigDecimal computeAvailableExposure(CreditQuota quota) {
        BigDecimal expLimit = effectiveExposureLimit(quota);
        BigDecimal usedExp = isNonRevolving(quota)
                ? nz(quota.getCumulativeDrawnExposure()).add(nz(quota.getPreOccupiedExposure()))
                : nz(quota.getExposureOccupied());
        BigDecimal avail = expLimit.subtract(usedExp);
        return avail.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : avail;
    }

    /**
     * 按循环/非循环规则计算可用名义额度投影（最低为 0）。
     */
    public static BigDecimal computeAvailableNominal(CreditQuota quota) {
        BigDecimal total = nz(quota.getTotalQuota());
        BigDecimal usedNom = isNonRevolving(quota)
                ? nz(quota.getCumulativeDrawnNominal()).add(nz(quota.getPreOccupiedNominal()))
                : nz(quota.getNominalOccupied());
        BigDecimal avail = total.subtract(usedNom);
        return avail.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : avail;
    }

    /**
     * 重算超限金额（nominal_over_limit_amt / over_limit_amt）与 available_exposure。
     */
    public static void refreshDerivedFields(CreditQuota quota) {
        BigDecimal preNom = nz(quota.getPreOccupiedNominal());
        BigDecimal confNom = nz(quota.getConfirmedNominal());
        BigDecimal nomOcc = preNom.add(confNom);
        quota.setNominalOccupied(nomOcc);

        BigDecimal preExp = nz(quota.getPreOccupiedExposure());
        BigDecimal confExp = nz(quota.getConfirmedExposure());
        BigDecimal expOcc = preExp.add(confExp);
        quota.setExposureOccupied(expOcc);

        BigDecimal nomOver = nomOcc.subtract(nz(quota.getTotalQuota()));
        quota.setNominalOverLimitAmt(nomOver.compareTo(BigDecimal.ZERO) > 0 ? nomOver : BigDecimal.ZERO);

        BigDecimal expOver = expOcc.subtract(effectiveExposureLimit(quota));
        quota.setOverLimitAmt(expOver.compareTo(BigDecimal.ZERO) > 0 ? expOver : BigDecimal.ZERO);

        quota.setAvailableExposure(computeAvailableExposure(quota));
    }

    /**
     * 判断节点当前是否超占（名义超占 或 敞口超占）。
     */
    public static boolean isOverOccupied(CreditQuota quota) {
        if (quota == null) {
            return false;
        }
        BigDecimal total = nz(quota.getTotalQuota());
        BigDecimal nomOcc = quota.getNominalOccupied() != null
                ? quota.getNominalOccupied()
                : nz(quota.getUsedQuota()).add(nz(quota.getFrozenQuota()));
        if (nomOcc.compareTo(total) > 0) {
            return true;
        }
        if (quota.getNominalOverLimitAmt() != null && quota.getNominalOverLimitAmt().compareTo(BigDecimal.ZERO) > 0) {
            return true;
        }
        if (quota.getOverLimitAmt() != null && quota.getOverLimitAmt().compareTo(BigDecimal.ZERO) > 0) {
            return true;
        }
        BigDecimal expOcc = nz(quota.getExposureOccupied());
        if (quota.getExposureLimitAmt() != null && expOcc.compareTo(quota.getExposureLimitAmt()) > 0) {
            return true;
        }
        return false;
    }

    /**
     * 校验四元账本六大不变量，违背时抛出 BusinessException（触发事务回滚）。
     * 1) 非负约束：预占/实占/缓释/累计提用均 >= 0
     * 2) 名义平衡方程：nominalOccupied == preOccupiedNominal + confirmedNominal
     * 3) 敞口平衡方程：exposureOccupied == preOccupiedExposure + confirmedExposure
     * 4) 敞口上界约束：exposureOccupied <= nominalOccupied
     * 5) 非循环累计下界：NON_REVOLVING 时 cumulativeDrawnNominal >= confirmedNominal 且 cumulativeDrawnExposure >= confirmedExposure
     * 6) 超限一致性：nominalOverLimitAmt == max(0, nominalOccupied - totalQuota) 且 overLimitAmt == max(0, exposureOccupied - exposureLimit)
     */
    public static void verifyInvariants(CreditQuota q) {
        if (q == null) {
            throw new BusinessException(UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
        }
        // 1) 非负约束
        if (nz(q.getPreOccupiedNominal()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getConfirmedNominal()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getMitigantDeducted()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getPreOccupiedExposure()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getConfirmedExposure()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getCumulativeDrawnNominal()).compareTo(BigDecimal.ZERO) < 0
                || nz(q.getCumulativeDrawnExposure()).compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[1-非负约束]校验失败");
        }
        // 2) 名义平衡方程
        BigDecimal expectedNom = nz(q.getPreOccupiedNominal()).add(nz(q.getConfirmedNominal()));
        if (nz(q.getNominalOccupied()).compareTo(expectedNom) != 0) {
            throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[2-名义平衡方程]校验失败");
        }
        // 3) 敞口平衡方程
        BigDecimal expectedExp = nz(q.getPreOccupiedExposure()).add(nz(q.getConfirmedExposure()));
        if (nz(q.getExposureOccupied()).compareTo(expectedExp) != 0) {
            throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[3-敞口平衡方程]校验失败");
        }
        // 4) 敞口 <= 名义
        if (nz(q.getExposureOccupied()).compareTo(nz(q.getNominalOccupied())) > 0) {
            throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[4-敞口不超名义]校验失败");
        }
        // 5) 非循环累计下界
        if (isNonRevolving(q)) {
            if (nz(q.getCumulativeDrawnNominal()).compareTo(nz(q.getConfirmedNominal())) < 0
                    || nz(q.getCumulativeDrawnExposure()).compareTo(nz(q.getConfirmedExposure())) < 0) {
                throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[5-非循环累计提用下界]校验失败");
            }
        }
        // 6) 超限一致性
        BigDecimal expectedNomOver = nz(q.getNominalOccupied()).subtract(nz(q.getTotalQuota()));
        if (expectedNomOver.compareTo(BigDecimal.ZERO) < 0) {
            expectedNomOver = BigDecimal.ZERO;
        }
        BigDecimal expectedExpOver = nz(q.getExposureOccupied()).subtract(effectiveExposureLimit(q));
        if (expectedExpOver.compareTo(BigDecimal.ZERO) < 0) {
            expectedExpOver = BigDecimal.ZERO;
        }
        if (nz(q.getNominalOverLimitAmt()).compareTo(expectedNomOver) != 0
                || nz(q.getOverLimitAmt()).compareTo(expectedExpOver) != 0) {
            throw new BusinessException(UqmsErrorCode.B023.getCode() + ": 账本不变量[6-超限一致性]校验失败");
        }
    }

    /**
     * 序列化四元账本快照 JSON（用于 t_credit_ledger_txn 的 before/after 快照）。
     */
    public static String snapshotJson(CreditQuota q) {
        if (q == null) {
            return "{}";
        }
        Map<String, Object> snap = new LinkedHashMap<>();
        snap.put("quotaId", q.getQuotaId());
        snap.put("quotaStatus", q.getQuotaStatus());
        snap.put("revolvingType", q.getRevolvingType());
        snap.put("totalQuota", nz(q.getTotalQuota()));
        snap.put("usedQuota", nz(q.getUsedQuota()));
        snap.put("availableQuota", nz(q.getAvailableQuota()));
        snap.put("frozenQuota", nz(q.getFrozenQuota()));
        snap.put("preOccupiedNominal", nz(q.getPreOccupiedNominal()));
        snap.put("confirmedNominal", nz(q.getConfirmedNominal()));
        snap.put("nominalOccupied", nz(q.getNominalOccupied()));
        snap.put("mitigantDeducted", nz(q.getMitigantDeducted()));
        snap.put("preOccupiedExposure", nz(q.getPreOccupiedExposure()));
        snap.put("confirmedExposure", nz(q.getConfirmedExposure()));
        snap.put("exposureOccupied", nz(q.getExposureOccupied()));
        snap.put("availableExposure", nz(q.getAvailableExposure()));
        snap.put("cumulativeDrawnNominal", nz(q.getCumulativeDrawnNominal()));
        snap.put("cumulativeDrawnExposure", nz(q.getCumulativeDrawnExposure()));
        snap.put("nominalOverLimitAmt", nz(q.getNominalOverLimitAmt()));
        snap.put("overLimitAmt", nz(q.getOverLimitAmt()));
        snap.put("version", q.getVersion() == null ? 0 : q.getVersion());
        try {
            return OBJECT_MAPPER.writeValueAsString(snap);
        } catch (JsonProcessingException e) {
            return "{\"error\":\"snapshot_serialize_failed\"}";
        }
    }

    public static String newTxnNo() {
        return "LTX" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    public static CreditLedgerTxn buildLedgerTxn(CreditQuota quota,
                                                 Long occupancyId,
                                                 String sourceSystem,
                                                 String idempotencyKey,
                                                 String businessRefNo,
                                                 LedgerTxnType txnType,
                                                 BigDecimal deltaNominal,
                                                 BigDecimal deltaMitigant,
                                                 BigDecimal deltaExposure,
                                                 String beforeSnapshotJson,
                                                 String afterSnapshotJson,
                                                 String operator,
                                                 String remark) {
        CreditLedgerTxn txn = new CreditLedgerTxn();
        txn.setTxnNo(newTxnNo());
        txn.setQuotaId(quota.getQuotaId());
        txn.setOccupancyId(occupancyId);
        txn.setCustomerId(quota.getCustomerId());
        txn.setSourceSystem(sourceSystem != null && !sourceSystem.isBlank() ? sourceSystem : "MANUAL");
        txn.setIdempotencyKey(idempotencyKey != null && !idempotencyKey.isBlank()
                ? idempotencyKey
                : txn.getTxnNo());
        txn.setBusinessRefNo(businessRefNo);
        txn.setTxnType(txnType.name());
        txn.setOrigCurrency(quota.getCurrency() != null && !quota.getCurrency().isBlank() ? quota.getCurrency() : "CNY");
        txn.setDeltaNominal(nz(deltaNominal));
        txn.setDeltaMitigant(nz(deltaMitigant));
        txn.setDeltaExposure(nz(deltaExposure));
        txn.setBeforeSnapshotJson(beforeSnapshotJson);
        txn.setAfterSnapshotJson(afterSnapshotJson);
        txn.setEventVersion(quota.getLastEventVersion() == null ? 0L : quota.getLastEventVersion());
        txn.setOperator(operator != null && !operator.isBlank() ? operator : "SYSTEM");
        txn.setRemark(remark);
        txn.setCreatedTime(LocalDateTime.now());
        return txn;
    }
}
