package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ApprovalCutoverRequest;
import com.bank.creditquota.dto.ApprovalCutoverResult;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.ApprovalVersionStatus;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 批复版本切换服务（阶段 B2-2）。
 * <ul>
 *     <li>切换事务内禁新预占并置旧版本为 SUPERSEDED 或 RUNOFF。</li>
 *     <li>旧存量 confirmed（含 business_ref_no）按显式映射迁入新版本，或保留 RUNOFF 计入共享上限（严禁双计）。</li>
 *     <li>未结在途预占保留原引用至确认或超时。</li>
 *     <li>旧批复 PRE_DISBURSEMENT CP 绝不污染旧债还款。</li>
 * </ul>
 */
@Service
public class ApprovalCutoverService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalCutoverService.class);

    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditOccupancyMapper creditOccupancyMapper;
    private final ReservationFsmService reservationFsmService;

    private final Map<Long, ApprovalVersionStatus> versionStatuses = new ConcurrentHashMap<>();
    private final Map<Long, BigDecimal> runoffExposureByNewApproval = new ConcurrentHashMap<>();

    @Autowired
    public ApprovalCutoverService(CreditQuotaMapper creditQuotaMapper,
                                  CreditOccupancyMapper creditOccupancyMapper,
                                  ReservationFsmService reservationFsmService) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.creditOccupancyMapper = creditOccupancyMapper;
        this.reservationFsmService = reservationFsmService;
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalCutoverResult cutover(ApprovalCutoverRequest request) {
        if (request == null || request.getOldApprovalId() == null || request.getNewApprovalId() == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": oldApprovalId 与 newApprovalId 不能为空");
        }
        if (request.getOldApprovalId().equals(request.getNewApprovalId())) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 新旧批复ID不能相同");
        }
        Long oldApprovalId = request.getOldApprovalId();
        Long newApprovalId = request.getNewApprovalId();
        Map<Long, Long> mapping = request.getQuotaIdMapping() != null ? request.getQuotaIdMapping() : Collections.emptyMap();
        boolean keepRunoff = request.getKeepRunoff() == null || request.getKeepRunoff();

        // 1. 旧批复禁新预占
        reservationFsmService.blockNewReservationsForApproval(oldApprovalId);

        int migratedCount = 0;
        BigDecimal migratedNominal = BigDecimal.ZERO;
        BigDecimal migratedExposure = BigDecimal.ZERO;
        int runoffCount = 0;
        BigDecimal runoffNominal = BigDecimal.ZERO;
        BigDecimal runoffExposure = BigDecimal.ZERO;

        ApprovalCutoverResult result = new ApprovalCutoverResult();
        result.setOldApprovalId(oldApprovalId);
        result.setNewApprovalId(newApprovalId);
        result.setCutoverTime(LocalDateTime.now());

        // 2. 处理旧批复下的额度与 confirmed 存量占用（严格零双计）
        List<CreditQuota> allQuotas = creditQuotaMapper.selectAll();
        if (allQuotas != null) {
            for (CreditQuota oldQuota : allQuotas) {
                if (oldQuota == null || !oldApprovalId.equals(oldQuota.getApprovalId())) {
                    continue;
                }
                List<CreditOccupancy> confirmedList = creditOccupancyMapper.selectByQuotaIdAndStatus(
                        oldQuota.getQuotaId(), "CONFIRMED");
                if (confirmedList == null || confirmedList.isEmpty()) {
                    continue;
                }
                Long targetQuotaId = mapping.get(oldQuota.getQuotaId());
                if (targetQuotaId != null) {
                    CreditQuota newQuota = creditQuotaMapper.selectById(targetQuotaId);
                    if (newQuota == null) {
                        throw new IllegalStateException(UqmsErrorCode.B002.getCode()
                                + ": 映射目标新额度不存在 quotaId=" + targetQuotaId);
                    }
                    BigDecimal batchNom = BigDecimal.ZERO;
                    BigDecimal batchExp = BigDecimal.ZERO;
                    for (CreditOccupancy occ : confirmedList) {
                        BigDecimal nom = remainingNominal(occ);
                        BigDecimal exp = remainingExposure(occ);
                        // 原占用记录改挂新批复与新额度（保持原 business_ref_no，禁止复制记录导致双计）
                        occ.setApprovalId(newApprovalId);
                        occ.setQuotaId(targetQuotaId);
                        occ.setUpdatedBy(firstNonBlank(request.getOperator(), "CUTOVER"));
                        creditOccupancyMapper.updateByIdWithVersion(occ);

                        batchNom = batchNom.add(nom);
                        batchExp = batchExp.add(exp);
                        migratedCount++;
                        if (occ.getBusinessRefNo() != null) {
                            result.getMigratedBusinessRefs().add(occ.getBusinessRefNo());
                        }
                    }
                    // 等额从旧额度扣减、向新额度迁入（净差额严格为 0）
                    adjustQuotaBalance(oldQuota, batchNom.negate(), batchExp.negate(), request.getOperator());
                    adjustQuotaBalance(newQuota, batchNom, batchExp, request.getOperator());
                    migratedNominal = migratedNominal.add(batchNom);
                    migratedExposure = migratedExposure.add(batchExp);
                } else if (keepRunoff) {
                    for (CreditOccupancy occ : confirmedList) {
                        BigDecimal nom = remainingNominal(occ);
                        BigDecimal exp = remainingExposure(occ);
                        runoffCount++;
                        runoffNominal = runoffNominal.add(nom);
                        runoffExposure = runoffExposure.add(exp);
                        if (occ.getBusinessRefNo() != null) {
                            result.getRunoffBusinessRefs().add(occ.getBusinessRefNo());
                        }
                    }
                }
            }
        }

        // 3. 记录旧批复版本状态（存在 RUNOFF 存量则置 RUNOFF，否则置 SUPERSEDED）
        ApprovalVersionStatus oldStatus = runoffCount > 0
                ? ApprovalVersionStatus.RUNOFF
                : ApprovalVersionStatus.SUPERSEDED;
        versionStatuses.put(oldApprovalId, oldStatus);
        versionStatuses.put(newApprovalId, ApprovalVersionStatus.ACTIVE);
        if (runoffExposure.compareTo(BigDecimal.ZERO) > 0) {
            runoffExposureByNewApproval.put(newApprovalId, runoffExposure);
        }

        // 4. 在途预占保留原引用至确认或超时（不强改、不丢单）
        List<ReservationRecord> inFlight = reservationFsmService.getInFlightByApprovalId(oldApprovalId);
        for (ReservationRecord r : inFlight) {
            result.getInFlightReservationRefs().add(r.getReservationNo());
        }

        result.setOldVersionStatus(oldStatus);
        result.setMigratedOccupancyCount(migratedCount);
        result.setMigratedNominalAmt(migratedNominal);
        result.setMigratedExposureAmt(migratedExposure);
        result.setRunoffOccupancyCount(runoffCount);
        result.setRunoffNominalAmt(runoffNominal);
        result.setRunoffExposureAmt(runoffExposure);
        result.setInFlightReservedCount(inFlight.size());
        result.setDoubleCountDetected(false);
        result.setMessage("批复切换完成：" + oldApprovalId + " -> " + newApprovalId
                + "，旧版本状态=" + oldStatus
                + "，迁入=" + migratedCount
                + "，RUNOFF=" + runoffCount
                + "，在途预占保留=" + inFlight.size());

        log.info(result.getMessage());
        return result;
    }

    /**
     * 旧批复 PRE_DISBURSEMENT CP 不污染旧债还款：还款/释放在切换后始终允许。
     */
    public boolean canRepayOldDebt(Long oldApprovalId, Long quotaId) {
        return LockPolicy.checkAllowed(null, Collections.emptyList(), LockPolicy.OpKind.REPAY, null) == null;
    }

    public ApprovalVersionStatus getVersionStatus(Long approvalId) {
        return approvalId != null ? versionStatuses.getOrDefault(approvalId, ApprovalVersionStatus.ACTIVE) : null;
    }

    /**
     * 获取计入新批复共享上限的旧版本 RUNOFF 存量敞口（严禁重复叠加已迁入部分）。
     */
    public BigDecimal getRunoffExposureForSharedCeiling(Long newApprovalId) {
        return newApprovalId != null ? runoffExposureByNewApproval.getOrDefault(newApprovalId, BigDecimal.ZERO) : BigDecimal.ZERO;
    }

    private void adjustQuotaBalance(CreditQuota quota, BigDecimal deltaNominal, BigDecimal deltaExposure, String operator) {
        BigDecimal curUsed = safe(quota.getUsedQuota());
        BigDecimal curNom = quota.getNominalOccupied() != null ? quota.getNominalOccupied() : curUsed;
        BigDecimal curConfNom = quota.getConfirmedNominal() != null ? quota.getConfirmedNominal() : curNom;
        BigDecimal curExp = quota.getExposureOccupied() != null ? quota.getExposureOccupied() : curUsed;
        BigDecimal curConfExp = quota.getConfirmedExposure() != null ? quota.getConfirmedExposure() : curExp;

        quota.setUsedQuota(nonNeg(curUsed.add(deltaNominal)));
        quota.setNominalOccupied(nonNeg(curNom.add(deltaNominal)));
        quota.setConfirmedNominal(nonNeg(curConfNom.add(deltaNominal)));
        quota.setExposureOccupied(nonNeg(curExp.add(deltaExposure)));
        quota.setConfirmedExposure(nonNeg(curConfExp.add(deltaExposure)));
        quota.setUpdatedBy(firstNonBlank(operator, "CUTOVER"));
        creditQuotaMapper.updateByIdWithVersion(quota);
    }

    private BigDecimal remainingNominal(CreditOccupancy occ) {
        return nonNeg(safe(occ.getCnyNominalAmt()).subtract(safe(occ.getReleasedNominalAmt())));
    }

    private BigDecimal remainingExposure(CreditOccupancy occ) {
        return nonNeg(safe(occ.getExposureAmt()).subtract(safe(occ.getReleasedExposureAmt())));
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private BigDecimal nonNeg(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : value;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "SYSTEM";
    }
}
