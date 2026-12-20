package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ReconBatchItem;
import com.bank.creditquota.dto.ReconBatchRequest;
import com.bank.creditquota.dto.ReconBatchResult;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.ReconBreak;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.ReconBreakMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 日终文件差异池服务（阶段 C-2）。
 * <ul>
 *     <li>入站批次按 {@code file_date + batch_no}（及 {@code business_ref_no}）幂等防重。</li>
 *     <li>只比对已确认 {@code confirmed*} 账目，明确排除截止时点后的在途 {@code preOccupied}，避免误报差异。</li>
 *     <li>不平则写入 {@code t_recon_break} 并挂 {@code RECON_BREAK} 锁，<strong>严禁自动改账</strong>。</li>
 *     <li>人工勾对走 Maker-Checker（{@code target_type=RECON}），复核通过后<strong>仅精确解除 {@code RECON_BREAK} 锁</strong>。</li>
 * </ul>
 */
@Service
public class ReconBreakService {

    private static final Logger log = LoggerFactory.getLogger(ReconBreakService.class);

    public static final String LOCK_SOURCE_RECON_BREAK = "RECON_BREAK";
    public static final String LOCK_SCOPE_NEW_OCCUPY = "NEW_OCCUPY";
    public static final String LOCK_STATUS_ACTIVE = "ACTIVE";
    public static final String BREAK_STATUS_OPEN = "OPEN";
    public static final String BREAK_STATUS_RESOLVED = "RESOLVED";
    public static final String TARGET_TYPE_RECON = "RECON";
    public static final String ACTION_RESOLVE = "RESOLVE";

    private final ReconBreakMapper reconBreakMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditNodeLockMapper creditNodeLockMapper;
    private final ApprovalActionMapper approvalActionMapper;

    private final Set<String> processedBatchKeys = ConcurrentHashMap.newKeySet();

    @Autowired
    public ReconBreakService(ReconBreakMapper reconBreakMapper,
                             CreditQuotaMapper creditQuotaMapper,
                             CreditNodeLockMapper creditNodeLockMapper,
                             ApprovalActionMapper approvalActionMapper) {
        this.reconBreakMapper = reconBreakMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.creditNodeLockMapper = creditNodeLockMapper;
        this.approvalActionMapper = approvalActionMapper;
    }

    /**
     * 处理日终对账批次（幂等防重、排除在途预占、不平挂 RECON_BREAK 锁且严禁自动改账）。
     */
    public ReconBatchResult processBatch(ReconBatchRequest request) {
        if (request == null || request.getFileDate() == null
                || request.getBatchNo() == null || request.getBatchNo().isBlank()) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": fileDate 与 batchNo 不能为空");
        }
        LocalDate fileDate = request.getFileDate();
        String batchNo = request.getBatchNo().trim();
        String batchKey = fileDate + "|" + batchNo;

        ReconBatchResult result = new ReconBatchResult();
        result.setFileDate(fileDate);
        result.setBatchNo(batchNo);

        // 批次幂等防重（内存键 + DB 历史检查）
        List<ReconBreak> existingBatchBreaks = reconBreakMapper.selectByFileDateAndBatch(fileDate, batchNo);
        if (processedBatchKeys.contains(batchKey)
                || (existingBatchBreaks != null && !existingBatchBreaks.isEmpty())) {
            result.setIdempotentReplay(true);
            result.setBreaks(existingBatchBreaks != null ? existingBatchBreaks : List.of());
            result.setBreakCount(result.getBreaks().size());
            result.setMessage("批次已处理，幂等重放跳过重复记账与重复挂锁");
            return result;
        }

        List<ReconBatchItem> items = request.getItems() != null ? request.getItems() : List.of();
        result.setTotalItems(items.size());

        int excludedInFlight = 0;
        int matched = 0;
        int breakCount = 0;

        for (ReconBatchItem item : items) {
            if (item == null || item.getQuotaId() == null) {
                continue;
            }
            // 明确排除截止时点后的在途预占，避免误报差异
            if (item.isPreOccupiedInFlight()) {
                excludedInFlight++;
                continue;
            }

            String refNo = item.getBusinessRefNo() != null ? item.getBusinessRefNo().trim() : "";
            ReconBreak dup = reconBreakMapper.selectByFileDateBatchAndRef(fileDate, batchNo, refNo);
            if (dup != null) {
                continue;
            }

            CreditQuota quota = creditQuotaMapper.selectById(item.getQuotaId());
            if (quota == null) {
                throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 额度不存在 quotaId=" + item.getQuotaId());
            }

            // 只比对已确认 confirmed* 账目，严禁混入 preOccupied
            BigDecimal uqmsConfirmed = resolveConfirmedAmount(quota);
            BigDecimal coreConfirmed = safe(item.getCoreConfirmedAmt());
            BigDecimal diff = coreConfirmed.subtract(uqmsConfirmed);

            if (diff.compareTo(BigDecimal.ZERO) == 0) {
                matched++;
                continue;
            }

            // 不平：仅写 t_recon_break 并挂 RECON_BREAK 锁，严禁自动改账
            String lockRef = batchNo + ":" + refNo;
            CreditNodeLock lock = attachReconBreakLockIfAbsent(quota.getQuotaId(), lockRef, diff);

            ReconBreak reconBreak = new ReconBreak();
            reconBreak.setFileDate(fileDate);
            reconBreak.setBatchNo(batchNo);
            reconBreak.setBusinessRefNo(refNo);
            reconBreak.setQuotaId(quota.getQuotaId());
            reconBreak.setCustomerId(item.getCustomerId() != null ? item.getCustomerId() : quota.getCustomerId());
            reconBreak.setCoreConfirmedAmt(coreConfirmed);
            reconBreak.setUqmsConfirmedAmt(uqmsConfirmed);
            reconBreak.setDiffAmt(diff);
            reconBreak.setBreakType("CONFIRMED_AMT_MISMATCH");
            reconBreak.setBreakStatus(BREAK_STATUS_OPEN);
            reconBreak.setLockId(lock != null ? lock.getLockId() : null);
            reconBreak.setRemark(item.getRemark() != null ? item.getRemark()
                    : "日终核对差异 diff=" + diff.toPlainString() + "（不自动改账，已挂 RECON_BREAK 锁）");
            reconBreakMapper.insert(reconBreak);

            result.getBreaks().add(reconBreak);
            breakCount++;
            log.warn("日终对账不平: fileDate={}, batchNo={}, quotaId={}, refNo={}, diff={}",
                    fileDate, batchNo, quota.getQuotaId(), refNo, diff);
        }

        processedBatchKeys.add(batchKey);
        result.setExcludedInFlightCount(excludedInFlight);
        result.setMatchedCount(matched);
        result.setBreakCount(breakCount);
        result.setMessage("日终对账完成: total=" + items.size()
                + ", excludedInFlight=" + excludedInFlight
                + ", matched=" + matched
                + ", breaks=" + breakCount);
        return result;
    }

    /**
     * 发起人工勾对 Maker-Checker 复核单（target_type=RECON）。
     */
    public ApprovalAction submitManualReconcile(Long breakId, String requestedBy, String reason) {
        if (breakId == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": breakId 不能为空");
        }
        ReconBreak reconBreak = reconBreakMapper.selectById(breakId);
        if (reconBreak == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 差异记录不存在 breakId=" + breakId);
        }
        if (!BREAK_STATUS_OPEN.equalsIgnoreCase(reconBreak.getBreakStatus())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 差异单已处理 status=" + reconBreak.getBreakStatus());
        }
        ApprovalAction action = new ApprovalAction();
        action.setTargetType(TARGET_TYPE_RECON);
        action.setTargetId(breakId);
        action.setAction(ACTION_RESOLVE);
        action.setStatus(ApprovalActionStatus.PENDING.name());
        action.setExpectedVersion(0);
        action.setBeforeState("breakStatus=OPEN,diffAmt=" + safe(reconBreak.getDiffAmt()).toPlainString());
        action.setPayloadJson("{\"breakId\":" + breakId
                + ",\"quotaId\":" + reconBreak.getQuotaId()
                + ",\"batchNo\":\"" + reconBreak.getBatchNo()
                + "\",\"businessRefNo\":\"" + reconBreak.getBusinessRefNo() + "\"}");
        action.setReason(reason);
        action.setRequestedBy(requestedBy != null && !requestedBy.isBlank() ? requestedBy.trim() : "MAKER");
        action.setRequestedTime(LocalDateTime.now());
        approvalActionMapper.insert(action);
        return action;
    }

    /**
     * 人工勾对复核通过后，关闭差异单并<strong>仅精确解除 RECON_BREAK 锁</strong>（不动其他锁源）。
     */
    public ReconBreak completeApprovedReconcile(Long actionId, String remark) {
        if (actionId == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": actionId 不能为空");
        }
        ApprovalAction action = approvalActionMapper.selectById(actionId);
        if (action == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 复核单不存在 actionId=" + actionId);
        }
        if (!TARGET_TYPE_RECON.equalsIgnoreCase(action.getTargetType())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 非 RECON 复核单");
        }
        if (!ApprovalActionStatus.APPROVED.name().equalsIgnoreCase(action.getStatus())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 复核单尚未通过 status=" + action.getStatus());
        }
        if (action.getRequestedBy() != null && action.getRequestedBy().equals(action.getConfirmedBy())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 违反 Maker-Checker 防自审原则");
        }

        ReconBreak reconBreak = reconBreakMapper.selectById(action.getTargetId());
        if (reconBreak == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 差异记录不存在 breakId=" + action.getTargetId());
        }

        String lockRef = reconBreak.getBatchNo() + ":" + reconBreak.getBusinessRefNo();
        List<CreditNodeLock> reconLocks = creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                reconBreak.getQuotaId(), LOCK_SOURCE_RECON_BREAK, lockRef);
        if (reconLocks != null) {
            for (CreditNodeLock lock : reconLocks) {
                if (LOCK_SOURCE_RECON_BREAK.equals(lock.getLockSource())) {
                    creditNodeLockMapper.releaseLock(lock.getLockId(), action.getConfirmedBy(),
                            remark != null ? remark : "人工勾对复核通过，精确解除 RECON_BREAK 锁");
                }
            }
        }

        reconBreakMapper.resolveBreak(reconBreak.getBreakId(), actionId, action.getConfirmedBy(),
                remark != null ? remark : "人工勾对完成");
        reconBreak.setBreakStatus(BREAK_STATUS_RESOLVED);
        reconBreak.setApprovalActionId(actionId);
        reconBreak.setResolvedBy(action.getConfirmedBy());
        reconBreak.setResolvedTime(LocalDateTime.now());
        reconBreak.setRemark(remark != null ? remark : "人工勾对完成");
        return reconBreak;
    }

    public List<ReconBreak> listBreaks(String breakStatus, Long quotaId) {
        return reconBreakMapper.selectList(breakStatus, quotaId);
    }

    private CreditNodeLock attachReconBreakLockIfAbsent(Long quotaId, String sourceRefNo, BigDecimal diffAmt) {
        List<CreditNodeLock> existing = creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                quotaId, LOCK_SOURCE_RECON_BREAK, sourceRefNo);
        if (existing != null && !existing.isEmpty()) {
            return existing.get(0);
        }
        CreditNodeLock lock = new CreditNodeLock();
        lock.setQuotaId(quotaId);
        lock.setLockSource(LOCK_SOURCE_RECON_BREAK);
        lock.setLockScope(LOCK_SCOPE_NEW_OCCUPY);
        lock.setLockStatus(LOCK_STATUS_ACTIVE);
        lock.setSourceRefNo(sourceRefNo);
        lock.setLockReason("日终对账差异 diff=" + diffAmt.toPlainString() + "，挂起 RECON_BREAK 锁待人工勾对");
        lock.setLockedBy("SYSTEM_RECON_JOB");
        lock.setLockedTime(LocalDateTime.now());
        creditNodeLockMapper.insert(lock);
        return lock;
    }

    /**
     * 只取已确认账目字段 confirmedExposure -> confirmedNominal -> usedQuota，绝不混入 preOccupied。
     */
    private BigDecimal resolveConfirmedAmount(CreditQuota quota) {
        if (quota.getConfirmedExposure() != null) {
            return quota.getConfirmedExposure();
        }
        if (quota.getConfirmedNominal() != null) {
            return quota.getConfirmedNominal();
        }
        return safe(quota.getUsedQuota());
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
