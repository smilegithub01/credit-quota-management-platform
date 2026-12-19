package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.mitigant.MitigantAllocationRequest;
import com.bank.creditquota.dto.mitigant.MitigantAllocationResult;
import com.bank.creditquota.dto.mitigant.MitigantSyncRequest;
import com.bank.creditquota.dto.mitigant.MitigantSyncResult;
import com.bank.creditquota.entity.MitigantAllocation;
import com.bank.creditquota.entity.MitigantLedger;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.enums.MitigantMode;
import com.bank.creditquota.mapper.MitigantAllocationMapper;
import com.bank.creditquota.mapper.MitigantLedgerMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 低风险缓释域同步与分摊服务。
 *
 * <p>物理隔离红线：严禁读取或关联一般押品表 t_guarantee_collateral，仅允许低风险白名单缓释品冲减敞口。</p>
 */
@Service
@RequiredArgsConstructor
public class MitigantSyncService {

    public static final String ERR_NON_LOW_RISK_REJECTED = "UQMS-B020";
    public static final String ERR_MODE_CONFLICT = "UQMS-B021";
    public static final String ERR_OVER_ALLOCATION = "UQMS-B022";

    public static final String STATUS_VALID = "VALID";
    public static final String STATUS_PENDING_MATCH = "PENDING_MATCH";
    public static final String STATUS_FROZEN = "FROZEN";
    public static final String STATUS_SYNCED = "SYNCED";
    public static final String STATUS_BREACH_DETECTED = "BREACH_DETECTED";
    public static final String ALLOC_STATUS_ACTIVE = "ACTIVE";

    /** 低风险缓释品白名单 */
    public static final Set<String> LOW_RISK_WHITELIST = Set.of(
            "CASH_MARGIN",
            "CD_PLEDGE",
            "GOV_BOND",
            "BANK_GUARANTEE_SBLC",
            "LOW_RISK_LC"
    );

    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal ONE = BigDecimal.ONE;

    private final MitigantLedgerMapper mitigantLedgerMapper;
    private final MitigantAllocationMapper mitigantAllocationMapper;

    /**
     * 校验是否属于低风险缓释品白名单，一般押品一律拒 UQMS-B020（TC-07）。
     */
    public void validateLowRiskType(String mitigantType) {
        String normalized = mitigantType == null ? "" : mitigantType.trim().toUpperCase();
        if (!LOW_RISK_WHITELIST.contains(normalized)) {
            throw new BusinessException(409,
                    ERR_NON_LOW_RISK_REJECTED + ": 非低风险缓释品禁止冲减授信敞口，当前类型=" + mitigantType);
        }
    }

    /**
     * 校验同额度节点下挂载模式互斥：PER_CONTRACT 与 POOL_NETTING 严禁混用，冲突拒 UQMS-B021（TC-08）。
     */
    public void validatePoolModeExclusive(Long quotaId, MitigantMode targetMode, Long excludeMitigantId) {
        if (quotaId == null || targetMode == null) {
            return;
        }
        List<MitigantLedger> existing = mitigantLedgerMapper.selectByQuotaId(quotaId);
        if (existing == null || existing.isEmpty()) {
            return;
        }
        for (MitigantLedger ledger : existing) {
            if (excludeMitigantId != null && excludeMitigantId.equals(ledger.getMitigantId())) {
                continue;
            }
            if (STATUS_FROZEN.equalsIgnoreCase(ledger.getMitigantStatus())
                    || "RELEASED".equalsIgnoreCase(ledger.getMitigantStatus())
                    || "EXPIRED".equalsIgnoreCase(ledger.getMitigantStatus())) {
                continue;
            }
            if (ledger.getPoolMode() != null && !ledger.getPoolMode().equalsIgnoreCase(targetMode.name())) {
                throw new BusinessException(409,
                        ERR_MODE_CONFLICT + ": 额度节点 quotaId=" + quotaId
                                + " 已存在模式 " + ledger.getPoolMode()
                                + "，禁止混用 " + targetMode.name());
            }
        }
    }

    /**
     * 折人民币净值计算：net_cny_amt = orig_face_amt × fx_rate × (1 - haircut_rate)，保留 2 位小数 HALF_UP（TC-05）。
     */
    public BigDecimal calculateNetCnyAmt(BigDecimal origFaceAmt, BigDecimal fxRate, BigDecimal haircutRate) {
        BigDecimal face = safeNonNegative(origFaceAmt, "origFaceAmt");
        BigDecimal rate = fxRate == null ? ONE : fxRate;
        if (rate.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(400, "UQMS-B001: 折算汇率必须大于 0");
        }
        BigDecimal haircut = haircutRate == null ? BigDecimal.ZERO : haircutRate;
        if (haircut.compareTo(BigDecimal.ZERO) < 0 || haircut.compareTo(ONE) > 0) {
            throw new BusinessException(400, "UQMS-B001: haircut_rate 必须在 [0, 1] 区间内");
        }
        return face.multiply(rate)
                .multiply(ONE.subtract(haircut))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * 同步低风险缓释品台账：
     * - 支持白名单校验（TC-07）
     * - 支持两层挂载互斥（TC-08）
     * - 支持跨币种折算 + haircut + 封顶抵扣溢出计算（TC-05）
     * - 支持净额全量覆盖语义，失效/司法查封可传 0 并产出 COLLATERAL_BREACH 缺口（TC-04）
     * - 支持缓释先到暂挂 PENDING_MATCH（TC-16）
     */
    @Transactional(rollbackFor = Exception.class)
    public MitigantSyncResult syncMitigant(MitigantSyncRequest request) {
        if (request == null) {
            throw new BusinessException(400, "UQMS-B001: 缓释同步请求不能为空");
        }

        // 1. 低风险白名单硬校验（TC-07）
        validateLowRiskType(request.getMitigantType());
        String normalizedType = request.getMitigantType().trim().toUpperCase();
        MitigantMode mode = request.getPoolMode() == null ? MitigantMode.PER_CONTRACT : request.getPoolMode();
        String currency = (request.getOrigCurrency() == null || request.getOrigCurrency().isBlank())
                ? "CNY" : request.getOrigCurrency().trim().toUpperCase();
        BigDecimal fxRate = request.getFxRate() == null ? ONE : request.getFxRate().setScale(6, RoundingMode.HALF_UP);
        BigDecimal haircutRate = request.getHaircutRate() == null
                ? BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP)
                : request.getHaircutRate().setScale(6, RoundingMode.HALF_UP);
        BigDecimal origFaceAmt = request.getOrigFaceAmt() == null
                ? ZERO
                : safeNonNegative(request.getOrigFaceAmt(), "origFaceAmt").setScale(2, RoundingMode.HALF_UP);

        // 2. 计算或全量覆盖净额（TC-05 / TC-04）
        BigDecimal newNetCnyAmt;
        if (request.getOverrideNetCnyAmt() != null) {
            newNetCnyAmt = safeNonNegative(request.getOverrideNetCnyAmt(), "overrideNetCnyAmt")
                    .setScale(2, RoundingMode.HALF_UP);
        } else {
            newNetCnyAmt = calculateNetCnyAmt(origFaceAmt, fxRate, haircutRate);
        }

        // 3. 查重（按 externalRefNo 或 mitigantNo）
        MitigantLedger existing = null;
        if (request.getExternalRefNo() != null && !request.getExternalRefNo().isBlank()) {
            existing = mitigantLedgerMapper.selectByExternalRefNo(request.getExternalRefNo().trim());
        }
        if (existing == null && request.getMitigantNo() != null && !request.getMitigantNo().isBlank()) {
            existing = mitigantLedgerMapper.selectByMitigantNo(request.getMitigantNo().trim());
        }

        Long targetQuotaId = request.getQuotaId();
        if (targetQuotaId == null && existing != null) {
            targetQuotaId = existing.getQuotaId();
        }

        // 4. 同节点两层挂载互斥校验（TC-08）
        if (targetQuotaId != null) {
            validatePoolModeExclusive(targetQuotaId, mode, existing == null ? null : existing.getMitigantId());
        }

        // 5. 封顶抵扣与溢出金额
        BigDecimal appliedDeductAmt = newNetCnyAmt;
        BigDecimal overflowAmt = ZERO;
        if (request.getTargetExposureAmt() != null) {
            BigDecimal targetExposure = safeNonNegative(request.getTargetExposureAmt(), "targetExposureAmt")
                    .setScale(2, RoundingMode.HALF_UP);
            if (newNetCnyAmt.compareTo(targetExposure) > 0) {
                appliedDeductAmt = targetExposure;
                overflowAmt = newNetCnyAmt.subtract(targetExposure).setScale(2, RoundingMode.HALF_UP);
            }
        }

        // 6. 已分配净额 & 缺口检测（TC-04） & 缓释先到暂挂（TC-16）
        BigDecimal allocatedAmt = existing == null || existing.getAllocatedCnyAmt() == null
                ? ZERO
                : existing.getAllocatedCnyAmt().setScale(2, RoundingMode.HALF_UP);
        BigDecimal shortfallAmt = ZERO;
        String ledgerStatus;
        String resultStatus;
        LockSource lockSource = null;
        String message;

        if (targetQuotaId == null) {
            ledgerStatus = STATUS_PENDING_MATCH;
            resultStatus = STATUS_PENDING_MATCH;
            message = "缓释先到未绑定额度节点，已暂挂 PENDING_MATCH";
        } else if (newNetCnyAmt.compareTo(allocatedAmt) < 0) {
            shortfallAmt = allocatedAmt.subtract(newNetCnyAmt).setScale(2, RoundingMode.HALF_UP);
            ledgerStatus = newNetCnyAmt.compareTo(ZERO) == 0 ? STATUS_FROZEN : STATUS_VALID;
            resultStatus = STATUS_BREACH_DETECTED;
            lockSource = LockSource.COLLATERAL_BREACH;
            message = "缓释净额低于已分配净额，待熔断缺口=" + shortfallAmt.toPlainString();
        } else {
            ledgerStatus = STATUS_VALID;
            resultStatus = STATUS_SYNCED;
            message = "低风险缓释同步成功";
        }

        BigDecimal availableAmt = newNetCnyAmt.subtract(allocatedAmt).max(ZERO).setScale(2, RoundingMode.HALF_UP);

        // 7. 落库
        MitigantLedger record = existing == null ? new MitigantLedger() : existing;
        if (record.getMitigantNo() == null || record.getMitigantNo().isBlank()) {
            record.setMitigantNo(
                    (request.getMitigantNo() != null && !request.getMitigantNo().isBlank())
                            ? request.getMitigantNo().trim()
                            : "MIT-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase()
            );
        }
        record.setCustomerId(request.getCustomerId());
        record.setQuotaId(targetQuotaId);
        record.setMitigantType(normalizedType);
        record.setPoolMode(mode.name());
        record.setOrigCurrency(currency);
        record.setOrigFaceAmt(origFaceAmt);
        record.setHaircutRate(haircutRate);
        record.setFxRate(fxRate);
        record.setNetCnyAmt(newNetCnyAmt);
        record.setAllocatedCnyAmt(allocatedAmt);
        record.setAvailableCnyAmt(availableAmt);
        record.setMaturityDate(request.getMaturityDate());
        record.setValuationDate(request.getValuationDate() != null ? request.getValuationDate() : LocalDate.now());
        record.setMitigantStatus(ledgerStatus);
        record.setExternalRefNo(request.getExternalRefNo());
        record.setRemark(request.getRemark());
        record.setUpdatedBy(request.getOperator());

        if (existing == null) {
            record.setVersion(0);
            record.setCreatedBy(request.getOperator());
            mitigantLedgerMapper.insert(record);
        } else {
            mitigantLedgerMapper.updateById(record);
        }

        // 8. 组装结果
        MitigantSyncResult result = new MitigantSyncResult();
        result.setStatus(resultStatus);
        result.setMitigantId(record.getMitigantId());
        result.setMitigantNo(record.getMitigantNo());
        result.setQuotaId(targetQuotaId);
        result.setMitigantType(normalizedType);
        result.setPoolMode(mode);
        result.setOrigCurrency(currency);
        result.setOrigFaceAmt(origFaceAmt);
        result.setFxRate(fxRate);
        result.setHaircutRate(haircutRate);
        result.setNetCnyAmt(newNetCnyAmt);
        result.setAppliedDeductAmt(appliedDeductAmt);
        result.setOverflowAmt(overflowAmt);
        result.setAllocatedCnyAmt(allocatedAmt);
        result.setAvailableCnyAmt(availableAmt);
        result.setBreachShortfallAmt(shortfallAmt);
        result.setLockSource(lockSource);
        result.setMessage(message);
        return result;
    }

    /**
     * 一担保多笔分摊总量守卫：分摊累计严禁超过 net_cny_amt，超额拒 UQMS-B022（TC-06）。
     */
    @Transactional(rollbackFor = Exception.class)
    public MitigantAllocationResult allocateMitigant(MitigantAllocationRequest request) {
        if (request == null || request.getMitigantId() == null || request.getQuotaId() == null) {
            throw new BusinessException(400, "UQMS-B001: mitigantId 与 quotaId 不能为空");
        }
        BigDecimal requestAmt = safeNonNegative(request.getRequestAmt(), "requestAmt").setScale(2, RoundingMode.HALF_UP);
        if (requestAmt.compareTo(ZERO) <= 0) {
            throw new BusinessException(400, "UQMS-B001: 分摊金额必须大于 0");
        }

        MitigantLedger ledger = mitigantLedgerMapper.selectById(request.getMitigantId());
        if (ledger == null) {
            throw new BusinessException(404, "UQMS-B002: 缓释品台账不存在，mitigantId=" + request.getMitigantId());
        }
        validateLowRiskType(ledger.getMitigantType());

        MitigantMode mode = request.getPoolMode() != null
                ? request.getPoolMode()
                : MitigantMode.valueOf(ledger.getPoolMode());
        validatePoolModeExclusive(request.getQuotaId(), mode, ledger.getMitigantId());

        BigDecimal currentAllocated = mitigantAllocationMapper.sumActiveAllocatedByMitigantId(ledger.getMitigantId());
        if (currentAllocated == null) {
            currentAllocated = ZERO;
        }
        BigDecimal netCnyAmt = ledger.getNetCnyAmt() == null ? ZERO : ledger.getNetCnyAmt();
        BigDecimal nextTotalAllocated = currentAllocated.add(requestAmt).setScale(2, RoundingMode.HALF_UP);

        // 总量守卫（TC-06）
        if (nextTotalAllocated.compareTo(netCnyAmt) > 0) {
            throw new BusinessException(409,
                    ERR_OVER_ALLOCATION + ": 缓释分摊累计(" + nextTotalAllocated.toPlainString()
                            + ")超过净值上限(" + netCnyAmt.toPlainString() + ")，mitigantId=" + ledger.getMitigantId());
        }

        MitigantAllocation allocation = new MitigantAllocation();
        allocation.setMitigantId(ledger.getMitigantId());
        allocation.setQuotaId(request.getQuotaId());
        allocation.setOccupancyId(request.getOccupancyId());
        allocation.setAllocatedCnyAmt(requestAmt);
        allocation.setReleasedCnyAmt(ZERO);
        allocation.setAllocationStatus(ALLOC_STATUS_ACTIVE);
        allocation.setRemark(request.getRemark());
        allocation.setCreatedBy(request.getOperator());
        allocation.setUpdatedBy(request.getOperator());
        mitigantAllocationMapper.insert(allocation);

        BigDecimal remaining = netCnyAmt.subtract(nextTotalAllocated).setScale(2, RoundingMode.HALF_UP);
        ledger.setAllocatedCnyAmt(nextTotalAllocated);
        ledger.setAvailableCnyAmt(remaining);
        ledger.setUpdatedBy(request.getOperator());
        mitigantLedgerMapper.updateById(ledger);

        MitigantAllocationResult result = new MitigantAllocationResult();
        result.setAllocationId(allocation.getAllocationId());
        result.setMitigantId(ledger.getMitigantId());
        result.setQuotaId(request.getQuotaId());
        result.setOccupancyId(request.getOccupancyId());
        result.setAllocatedCnyAmt(requestAmt);
        result.setTotalAllocatedCnyAmt(nextTotalAllocated);
        result.setRemainingAvailableAmt(remaining);
        result.setStatus(ALLOC_STATUS_ACTIVE);
        return result;
    }

    private BigDecimal safeNonNegative(BigDecimal value, String fieldName) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(400, "UQMS-B001: " + fieldName + " 不能为空且不能为负数");
        }
        return value;
    }
}
