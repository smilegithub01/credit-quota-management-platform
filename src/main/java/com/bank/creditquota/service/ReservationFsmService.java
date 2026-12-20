package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.CpGateCheckResult;
import com.bank.creditquota.dto.ReservationFsmRequest;
import com.bank.creditquota.dto.ReservationRecord;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.enums.ReservationStatus;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 预占完整状态机与幂等契约服务（阶段 B2-2，不含核心适配器）。
 * <ul>
 *     <li>状态机：RESERVED -> CONFIRMED / PARTIAL_CONFIRMED / CANCELLED / EXPIRED / LATE_CONFIRMED</li>
 *     <li>强制幂等键：预占 requestId，确认 coreTxnNo</li>
 *     <li>正常确认重检 CP 与锁；若核心已出账但预占刚超时，允许 LATE_CONFIRMED 强入账
 *         （必要时抬 over_limit_amt + 产告警/RECON_BREAK），绝不丢真放款</li>
 *     <li>支持部分确认释放余量与显式取消</li>
 * </ul>
 */
@Service
public class ReservationFsmService {

    private static final Logger log = LoggerFactory.getLogger(ReservationFsmService.class);

    public static final String ALERT_RECON_BREAK = "RECON_BREAK";
    public static final String WARNING_TYPE_LATE_CONFIRMED = "LATE_CONFIRMED";

    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditNodeLockMapper creditNodeLockMapper;
    private final CpGateService cpGateService;
    private final CreditLedgerTxnMapper ledgerTxnMapper;
    private final RiskWarningMapper riskWarningMapper;

    private final Map<String, ReservationRecord> byReservationNo = new ConcurrentHashMap<>();
    private final Map<String, String> byRequestId = new ConcurrentHashMap<>();
    private final Map<String, String> byCoreTxnNo = new ConcurrentHashMap<>();
    private final Set<Long> blockedApprovalsForNewReserve = ConcurrentHashMap.newKeySet();

    @Autowired
    public ReservationFsmService(CreditQuotaMapper creditQuotaMapper,
                                 CreditNodeLockMapper creditNodeLockMapper,
                                 CpGateService cpGateService,
                                 @Autowired(required = false) CreditLedgerTxnMapper ledgerTxnMapper,
                                 @Autowired(required = false) RiskWarningMapper riskWarningMapper) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.creditNodeLockMapper = creditNodeLockMapper;
        this.cpGateService = cpGateService;
        this.ledgerTxnMapper = ledgerTxnMapper;
        this.riskWarningMapper = riskWarningMapper;
    }

    /**
     * 发起预占（强制幂等键 requestId）。
     */
    public synchronized ReservationRecord reserve(ReservationFsmRequest request, LocalDate today) {
        if (request == null || isBlank(request.getRequestId())) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 预占强制幂等键 requestId 不能为空");
        }
        String reqKey = request.getRequestId().trim();
        String existingNo = byRequestId.get(reqKey);
        if (existingNo != null) {
            ReservationRecord replay = copyOf(byReservationNo.get(existingNo));
            replay.setIdempotentReplay(true);
            return replay;
        }
        if (request.getQuotaId() == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": quotaId 不能为空");
        }
        BigDecimal nominal = safe(request.getNominalAmt());
        BigDecimal exposure = request.getExposureAmt() != null ? request.getExposureAmt() : nominal;
        if (nominal.compareTo(BigDecimal.ZERO) <= 0 || exposure.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 预占金额必须大于 0");
        }
        if (request.getApprovalId() != null && blockedApprovalsForNewReserve.contains(request.getApprovalId())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 旧批复已切换为 SUPERSEDED/RUNOFF，禁止新预占");
        }

        CreditQuota quota = creditQuotaMapper.selectById(request.getQuotaId());
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 目标额度不存在 quotaId=" + request.getQuotaId());
        }
        Long approvalId = request.getApprovalId() != null ? request.getApprovalId() : quota.getApprovalId();

        // 预占前校验锁与到期状态
        List<CreditNodeLock> activeLocks = creditNodeLockMapper.selectActiveByQuotaId(quota.getQuotaId());
        String lockErr = LockPolicy.checkAllowed(quota, activeLocks, LockPolicy.OpKind.NEW_OCCUPY,
                today != null ? today : LocalDate.now());
        if (lockErr != null) {
            throw new IllegalStateException(lockErr);
        }

        // 预占前校验 CP 硬闸门
        CpGateCheckResult cpResult = cpGateService.checkGate(approvalId, quota.getQuotaId());
        if (!cpResult.isAllowed()) {
            throw new IllegalStateException(UqmsErrorCode.B023.getCode() + ": " + cpResult.getMessage());
        }

        String resNo = isBlank(request.getReservationNo())
                ? "RSV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase()
                : request.getReservationNo().trim();
        LocalDateTime now = LocalDateTime.now();

        ReservationRecord record = new ReservationRecord();
        record.setReservationNo(resNo);
        record.setRequestId(reqKey);
        record.setQuotaId(quota.getQuotaId());
        record.setApprovalId(approvalId);
        record.setCustomerId(isBlank(request.getCustomerId()) ? quota.getCustomerId() : request.getCustomerId());
        record.setBusinessSystem(request.getBusinessSystem());
        record.setBusinessRefNo(request.getBusinessRefNo());
        record.setProductCode(request.getProductCode());
        record.setStatus(ReservationStatus.RESERVED);
        record.setReservedNominalAmt(nominal);
        record.setReservedExposureAmt(exposure);
        record.setConfirmedNominalAmt(BigDecimal.ZERO);
        record.setConfirmedExposureAmt(BigDecimal.ZERO);
        record.setReleasedNominalAmt(BigDecimal.ZERO);
        record.setReleasedExposureAmt(BigDecimal.ZERO);
        record.setOverLimitAmt(BigDecimal.ZERO);
        record.setExpireAt(request.getExpireAt() != null ? request.getExpireAt() : now.plusHours(24));
        record.setCreatedTime(now);
        record.setUpdatedTime(now);
        record.setIdempotentReplay(false);

        byReservationNo.put(resNo, record);
        byRequestId.put(reqKey, resNo);
        return copyOf(record);
    }

    /**
     * 确认实占（强制幂等键 coreTxnNo）。
     * <ul>
     *     <li>正常 RESERVED 未超时：重检 CP 与锁；全额 -> CONFIRMED，部分 -> PARTIAL_CONFIRMED 并释放余量。</li>
     *     <li>已超时 EXPIRED 或过期但核心已出账：允许 LATE_CONFIRMED 强入账（抬 over_limit_amt + RECON_BREAK 告警）。</li>
     * </ul>
     */
    public synchronized ReservationRecord confirm(ReservationFsmRequest request, LocalDateTime nowOverride) {
        if (request == null || isBlank(request.getCoreTxnNo())) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 确认强制幂等键 coreTxnNo 不能为空");
        }
        String coreKey = request.getCoreTxnNo().trim();
        String existingByTxn = byCoreTxnNo.get(coreKey);
        if (existingByTxn != null) {
            ReservationRecord replay = copyOf(byReservationNo.get(existingByTxn));
            replay.setIdempotentReplay(true);
            return replay;
        }
        if (isBlank(request.getReservationNo())) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": reservationNo 不能为空");
        }
        ReservationRecord record = byReservationNo.get(request.getReservationNo().trim());
        if (record == null) {
            throw new IllegalStateException(UqmsErrorCode.B011.getCode() + ": 预占记录不存在 reservationNo=" + request.getReservationNo());
        }
        if (record.getStatus() == ReservationStatus.CANCELLED) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 已取消的预占不可确认");
        }
        if (record.getStatus().isTerminal()) {
            throw new IllegalStateException(UqmsErrorCode.B010.getCode() + ": 预占已处于终态 status=" + record.getStatus());
        }

        LocalDateTime now = nowOverride != null ? nowOverride : LocalDateTime.now();
        BigDecimal confirmNominal = request.getNominalAmt() != null ? request.getNominalAmt() : record.getReservedNominalAmt();
        BigDecimal confirmExposure = request.getExposureAmt() != null ? request.getExposureAmt() : record.getReservedExposureAmt();
        if (confirmNominal.compareTo(BigDecimal.ZERO) <= 0 || confirmExposure.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 确认金额必须大于 0");
        }
        if (confirmNominal.compareTo(record.getReservedNominalAmt()) > 0
                || confirmExposure.compareTo(record.getReservedExposureAmt()) > 0) {
            throw new IllegalStateException(UqmsErrorCode.B009.getCode() + ": 确认金额不得超过原预占金额");
        }

        CreditQuota quota = creditQuotaMapper.selectById(record.getQuotaId());
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 目标额度不存在 quotaId=" + record.getQuotaId());
        }

        boolean isLate = record.getStatus() == ReservationStatus.EXPIRED
                || (record.getExpireAt() != null && now.isAfter(record.getExpireAt()));

        if (isLate) {
            // 超时强入账 LATE_CONFIRMED：绝不丢真放款，必要时抬 over_limit_amt + RECON_BREAK 告警
            BigDecimal limit = quota.getExposureLimitAmt() != null ? quota.getExposureLimitAmt() : safe(quota.getTotalQuota());
            BigDecimal occupied = quota.getExposureOccupied() != null ? quota.getExposureOccupied() : safe(quota.getUsedQuota());
            BigDecimal newOccupied = occupied.add(confirmExposure);
            BigDecimal overLimit = newOccupied.compareTo(limit) > 0 ? newOccupied.subtract(limit) : BigDecimal.ZERO;

            record.setStatus(ReservationStatus.LATE_CONFIRMED);
            record.setCoreTxnNo(coreKey);
            record.setConfirmedNominalAmt(confirmNominal);
            record.setConfirmedExposureAmt(confirmExposure);
            record.setReleasedNominalAmt(record.getReservedNominalAmt().subtract(confirmNominal));
            record.setReleasedExposureAmt(record.getReservedExposureAmt().subtract(confirmExposure));
            record.setOverLimitAmt(overLimit);
            record.setAlertCode(ALERT_RECON_BREAK);
            record.setAlertMessage(overLimit.compareTo(BigDecimal.ZERO) > 0
                    ? "预占超时后核心已出账，LATE_CONFIRMED 强入账并抬升超限金额 " + overLimit.toPlainString() + " 元"
                    : "预占超时后核心已出账，LATE_CONFIRMED 强入账（未超限），需对账复核");
            record.setUpdatedTime(now);

            byCoreTxnNo.put(coreKey, record.getReservationNo());
            emitLateConfirmAudit(record, overLimit, now);
            return copyOf(record);
        }

        // 正常确认：重检 CP 与锁
        List<CreditNodeLock> activeLocks = creditNodeLockMapper.selectActiveByQuotaId(quota.getQuotaId());
        String lockErr = LockPolicy.checkAllowed(quota, activeLocks, LockPolicy.OpKind.NEW_OCCUPY, now.toLocalDate());
        if (lockErr != null) {
            throw new IllegalStateException(lockErr);
        }
        CpGateCheckResult cpResult = cpGateService.checkGate(record.getApprovalId(), quota.getQuotaId());
        if (!cpResult.isAllowed()) {
            throw new IllegalStateException(UqmsErrorCode.B023.getCode() + ": " + cpResult.getMessage());
        }

        boolean isPartial = confirmNominal.compareTo(record.getReservedNominalAmt()) < 0
                || confirmExposure.compareTo(record.getReservedExposureAmt()) < 0;
        record.setStatus(isPartial ? ReservationStatus.PARTIAL_CONFIRMED : ReservationStatus.CONFIRMED);
        record.setCoreTxnNo(coreKey);
        record.setConfirmedNominalAmt(confirmNominal);
        record.setConfirmedExposureAmt(confirmExposure);
        record.setReleasedNominalAmt(record.getReservedNominalAmt().subtract(confirmNominal));
        record.setReleasedExposureAmt(record.getReservedExposureAmt().subtract(confirmExposure));
        record.setUpdatedTime(now);
        byCoreTxnNo.put(coreKey, record.getReservationNo());
        return copyOf(record);
    }

    /**
     * 显式取消预占（RESERVED -> CANCELLED），释放全部预占余量。
     */
    public synchronized ReservationRecord cancel(String reservationNo, String operator, String reason) {
        ReservationRecord record = requireExisting(reservationNo);
        if (record.getStatus() != ReservationStatus.RESERVED) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 仅 RESERVED 状态可取消，当前=" + record.getStatus());
        }
        record.setStatus(ReservationStatus.CANCELLED);
        record.setReleasedNominalAmt(record.getReservedNominalAmt());
        record.setReleasedExposureAmt(record.getReservedExposureAmt());
        record.setAlertMessage(reason);
        record.setUpdatedTime(LocalDateTime.now());
        return copyOf(record);
    }

    /**
     * 扫描超时预占并流转 RESERVED -> EXPIRED（仍保留记录以便后续核心真放款时触发 LATE_CONFIRMED）。
     */
    public synchronized List<ReservationRecord> scanAndExpire(LocalDateTime nowOverride) {
        LocalDateTime now = nowOverride != null ? nowOverride : LocalDateTime.now();
        List<ReservationRecord> expired = new ArrayList<>();
        for (ReservationRecord record : byReservationNo.values()) {
            if (record.getStatus() == ReservationStatus.RESERVED
                    && record.getExpireAt() != null
                    && now.isAfter(record.getExpireAt())) {
                record.setStatus(ReservationStatus.EXPIRED);
                record.setReleasedNominalAmt(record.getReservedNominalAmt());
                record.setReleasedExposureAmt(record.getReservedExposureAmt());
                record.setUpdatedTime(now);
                expired.add(copyOf(record));
            }
        }
        return expired;
    }

    public ReservationRecord getByReservationNo(String reservationNo) {
        if (isBlank(reservationNo)) {
            return null;
        }
        return copyOf(byReservationNo.get(reservationNo.trim()));
    }

    public List<ReservationRecord> getInFlightByApprovalId(Long approvalId) {
        if (approvalId == null) {
            return List.of();
        }
        return byReservationNo.values().stream()
                .filter(r -> approvalId.equals(r.getApprovalId()) && r.getStatus() == ReservationStatus.RESERVED)
                .map(this::copyOf)
                .collect(Collectors.toList());
    }

    /**
     * 供批复切换服务调用：禁止对旧批复发起新预占，但不影响已在途预占保留原引用至确认/超时。
     */
    public void blockNewReservationsForApproval(Long approvalId) {
        if (approvalId != null) {
            blockedApprovalsForNewReserve.add(approvalId);
        }
    }

    public boolean isNewReservationBlocked(Long approvalId) {
        return approvalId != null && blockedApprovalsForNewReserve.contains(approvalId);
    }

    private void emitLateConfirmAudit(ReservationRecord record, BigDecimal overLimit, LocalDateTime now) {
        if (riskWarningMapper != null) {
            RiskWarning warning = new RiskWarning();
            warning.setCustomerId(record.getCustomerId());
            warning.setWarningType(WARNING_TYPE_LATE_CONFIRMED);
            warning.setWarningCode(ALERT_RECON_BREAK);
            warning.setWarningTitle("预占超时强入账告警");
            warning.setWarningContent(record.getAlertMessage() + " [reservationNo=" + record.getReservationNo()
                    + ", coreTxnNo=" + record.getCoreTxnNo() + "]");
            warning.setRiskLevel(overLimit.compareTo(BigDecimal.ZERO) > 0 ? "HIGH" : "MEDIUM");
            warning.setWarningStatus("UNHANDLED");
            warning.setWarningDate(now);
            warning.setCreatedBy("SYSTEM_RESERVATION_FSM");
            warning.setCreatedTime(now);
            riskWarningMapper.insert(warning);
        }
        if (ledgerTxnMapper != null) {
            CreditLedgerTxn txn = new CreditLedgerTxn();
            txn.setTxnNo("TXN-LATE-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
            txn.setQuotaId(record.getQuotaId());
            txn.setCustomerId(record.getCustomerId());
            txn.setSourceSystem(record.getBusinessSystem() != null ? record.getBusinessSystem() : "CORE");
            txn.setIdempotencyKey(record.getCoreTxnNo());
            txn.setBusinessRefNo(record.getBusinessRefNo());
            txn.setTxnType(WARNING_TYPE_LATE_CONFIRMED);
            txn.setDeltaNominal(record.getConfirmedNominalAmt());
            txn.setDeltaMitigant(BigDecimal.ZERO);
            txn.setDeltaExposure(record.getConfirmedExposureAmt());
            txn.setOperator("SYSTEM_RESERVATION_FSM");
            txn.setRemark(record.getAlertMessage());
            txn.setCreatedTime(now);
            ledgerTxnMapper.insert(txn);
        }
        log.warn("触发 LATE_CONFIRMED 强入账: reservationNo={}, coreTxnNo={}, overLimit={}",
                record.getReservationNo(), record.getCoreTxnNo(), overLimit);
    }

    private ReservationRecord requireExisting(String reservationNo) {
        if (isBlank(reservationNo)) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": reservationNo 不能为空");
        }
        ReservationRecord record = byReservationNo.get(reservationNo.trim());
        if (record == null) {
            throw new IllegalStateException(UqmsErrorCode.B011.getCode() + ": 预占记录不存在 reservationNo=" + reservationNo);
        }
        return record;
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private ReservationRecord copyOf(ReservationRecord src) {
        if (src == null) {
            return null;
        }
        ReservationRecord dst = new ReservationRecord();
        dst.setReservationNo(src.getReservationNo());
        dst.setRequestId(src.getRequestId());
        dst.setCoreTxnNo(src.getCoreTxnNo());
        dst.setQuotaId(src.getQuotaId());
        dst.setApprovalId(src.getApprovalId());
        dst.setCustomerId(src.getCustomerId());
        dst.setBusinessSystem(src.getBusinessSystem());
        dst.setBusinessRefNo(src.getBusinessRefNo());
        dst.setProductCode(src.getProductCode());
        dst.setStatus(src.getStatus());
        dst.setReservedNominalAmt(src.getReservedNominalAmt());
        dst.setReservedExposureAmt(src.getReservedExposureAmt());
        dst.setConfirmedNominalAmt(src.getConfirmedNominalAmt());
        dst.setConfirmedExposureAmt(src.getConfirmedExposureAmt());
        dst.setReleasedNominalAmt(src.getReleasedNominalAmt());
        dst.setReleasedExposureAmt(src.getReleasedExposureAmt());
        dst.setOverLimitAmt(src.getOverLimitAmt());
        dst.setAlertCode(src.getAlertCode());
        dst.setAlertMessage(src.getAlertMessage());
        dst.setExpireAt(src.getExpireAt());
        dst.setCreatedTime(src.getCreatedTime());
        dst.setUpdatedTime(src.getUpdatedTime());
        dst.setIdempotentReplay(src.isIdempotentReplay());
        return dst;
    }
}
