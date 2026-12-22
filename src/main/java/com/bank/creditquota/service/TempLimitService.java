package com.bank.creditquota.service;

import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.dto.ExpiringQuotaItem;
import com.bank.creditquota.dto.TempLimitRecord;
import com.bank.creditquota.dto.TempLimitRequest;
import com.bank.creditquota.entity.ApprovalAction;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.ApprovalActionStatus;
import com.bank.creditquota.enums.TempLimitStatus;
import com.bank.creditquota.mapper.ApprovalActionMapper;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 临时额度生命周期服务与提前 30/7 天到期清单服务（数据库持久化版，零内存态）。
 * <ul>
 *     <li>审批申请与历史留痕持久化至 {@code t_approval_action}（target_type=TEMP_LIMIT）。</li>
 *     <li>生效 / 到期 / 撤销状态与金额持久化至 {@code t_credit_quota} 既有 V007 列
 *         （{@code temp_limit_amt} / {@code temp_expire_date} / {@code temp_status}），无需新增 DB 迁移。</li>
 *     <li>到期扫描清零可用临时额并置 {@code temp_status=EXPIRED}；若存量已超基础额，
 *         不动存量、只停新增（挂 {@code TEMP_EXPIRED} 锁）、允许还款。</li>
 * </ul>
 */
@Service
public class TempLimitService {

    private static final Logger log = LoggerFactory.getLogger(TempLimitService.class);

    public static final String TARGET_TYPE_TEMP_LIMIT = "TEMP_LIMIT";
    public static final String ACTION_INCREASE = "INCREASE";
    public static final String LOCK_SOURCE_TEMP_EXPIRED = "TEMP_EXPIRED";
    public static final String LOCK_SCOPE_NEW_OCCUPY = "NEW_OCCUPY";
    public static final String LOCK_STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_NONE = "NONE";

    private static final ObjectMapper JSON = new ObjectMapper();

    private final CreditQuotaMapper creditQuotaMapper;
    private final ApprovalActionMapper approvalActionMapper;
    private final CreditNodeLockMapper creditNodeLockMapper;

    @Autowired
    public TempLimitService(CreditQuotaMapper creditQuotaMapper,
                            ApprovalActionMapper approvalActionMapper,
                            CreditNodeLockMapper creditNodeLockMapper) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.approvalActionMapper = approvalActionMapper;
        this.creditNodeLockMapper = creditNodeLockMapper;
    }

    /**
     * 提交临时额度增额申请，强制走 t_approval_action Maker-Checker（target_type=TEMP_LIMIT）。
     */
    public TempLimitRecord submitTempLimitIncrease(TempLimitRequest request, String operator) {
        if (request == null || request.getQuotaId() == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": quotaId 不能为空");
        }
        if (request.getTempLimitAmt() == null || request.getTempLimitAmt().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 临时额度金额必须大于 0");
        }
        if (request.getEffectiveDate() == null || request.getExpireDate() == null
                || request.getExpireDate().isBefore(request.getEffectiveDate())) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": 临时额度起止日期非法");
        }
        CreditQuota quota = creditQuotaMapper.selectById(request.getQuotaId());
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 目标额度不存在 quotaId=" + request.getQuotaId());
        }

        String requestedBy = firstNonBlank(operator, request.getRequestedBy(), "MAKER");
        BigDecimal baseLimit = resolveBaseLimit(quota);
        String tempLimitId = "TMP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        LocalDateTime now = LocalDateTime.now();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tempLimitId", tempLimitId);
        payload.put("tempLimitAmt", request.getTempLimitAmt().toPlainString());
        payload.put("effectiveDate", request.getEffectiveDate().toString());
        payload.put("expireDate", request.getExpireDate().toString());

        ApprovalAction action = new ApprovalAction();
        action.setTargetType(TARGET_TYPE_TEMP_LIMIT);
        action.setTargetId(quota.getQuotaId());
        action.setAction(ACTION_INCREASE);
        action.setStatus(ApprovalActionStatus.PENDING.name());
        action.setExpectedVersion(quota.getVersion() != null ? quota.getVersion() : 0);
        action.setBeforeState("baseLimit=" + baseLimit.toPlainString());
        action.setPayloadJson(toJson(payload));
        action.setReason(request.getReason());
        action.setRequestedBy(requestedBy);
        action.setRequestedTime(now);
        approvalActionMapper.insert(action);

        log.info("临时额度申请已落库: quotaId={}, tempLimitId={}, actionId={}, amt={}, expireDate={}, requestedBy={}",
                quota.getQuotaId(), tempLimitId, action.getActionId(),
                request.getTempLimitAmt().toPlainString(), request.getExpireDate(), requestedBy);

        return buildRecordFromAction(action, quota);
    }

    /**
     * 在 Maker-Checker 复核通过（status=APPROVED 且 requestedBy != confirmedBy）后生效临时额度并持久化至 t_credit_quota。
     */
    public TempLimitRecord activateApprovedTempLimit(Long actionId) {
        if (actionId == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": actionId 不能为空");
        }
        ApprovalAction action = approvalActionMapper.selectById(actionId);
        if (action == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 复核单不存在 actionId=" + actionId);
        }
        if (!TARGET_TYPE_TEMP_LIMIT.equalsIgnoreCase(action.getTargetType())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 非 TEMP_LIMIT 复核单");
        }
        if (!ApprovalActionStatus.APPROVED.name().equalsIgnoreCase(action.getStatus())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 复核单尚未通过 status=" + action.getStatus());
        }
        if (action.getRequestedBy() != null && action.getRequestedBy().equals(action.getConfirmedBy())) {
            throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 违反 Maker-Checker 防自审原则");
        }

        Long quotaId = action.getTargetId();
        CreditQuota quota = quotaId != null ? creditQuotaMapper.selectById(quotaId) : null;
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 关联额度不存在 quotaId=" + quotaId);
        }

        Map<String, Object> payload = parsePayload(action.getPayloadJson());
        BigDecimal tempLimitAmt = parseDecimal(payload.get("tempLimitAmt"));
        LocalDate expireDate = parseDate(payload.get("expireDate"));
        if (tempLimitAmt == null || tempLimitAmt.compareTo(BigDecimal.ZERO) <= 0 || expireDate == null) {
            throw new IllegalStateException(UqmsErrorCode.B001.getCode()
                    + ": 复核单 payload 缺少合法临时额度金额或到期日 actionId=" + actionId);
        }

        String updatedBy = firstNonBlank(action.getConfirmedBy(), "CHECKER");
        creditQuotaMapper.updateTempLimit(quotaId, tempLimitAmt, expireDate, TempLimitStatus.ACTIVE.name(), updatedBy);

        quota.setTempLimitAmt(tempLimitAmt);
        quota.setTempExpireDate(expireDate);
        quota.setTempStatus(TempLimitStatus.ACTIVE.name());
        quota.setUpdatedBy(updatedBy);
        quota.setUpdatedTime(LocalDateTime.now());

        log.info("临时额度已生效并持久化: quotaId={}, actionId={}, amt={}, expireDate={}, confirmedBy={}",
                quotaId, actionId, tempLimitAmt.toPlainString(), expireDate, updatedBy);

        TempLimitRecord record = buildRecordFromAction(action, quota);
        record.setTempStatus(TempLimitStatus.ACTIVE);
        record.setTempLimitAmt(tempLimitAmt);
        record.setExpireDate(expireDate);
        record.setEffectiveLimitAmt(resolveBaseLimit(quota).add(tempLimitAmt));
        record.setConfirmedBy(action.getConfirmedBy());
        record.setUpdatedTime(quota.getUpdatedTime());
        return record;
    }

    /**
     * 撤销临时额度（待复核走 t_approval_action.cancelAction，生效中则清零 t_credit_quota 临时额并置 CANCELLED）。
     */
    public TempLimitRecord cancelTempLimit(Long quotaId, String operator, String reason) {
        if (quotaId == null) {
            throw new IllegalArgumentException(UqmsErrorCode.B001.getCode() + ": quotaId 不能为空");
        }
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 目标额度不存在 quotaId=" + quotaId);
        }
        String actor = firstNonBlank(operator, "OPERATOR");
        ApprovalAction latest = findLatestAction(quotaId);
        if (latest != null && ApprovalActionStatus.PENDING.name().equalsIgnoreCase(latest.getStatus())) {
            int updated = approvalActionMapper.cancelAction(latest.getActionId(), actor, reason);
            if (updated == 0) {
                throw new IllegalStateException(UqmsErrorCode.B003.getCode() + ": 仅发起人可撤销待复核临时额度申请");
            }
            latest.setStatus(ApprovalActionStatus.CANCELLED.name());
            latest.setReason(reason != null ? reason : latest.getReason());
            latest.setConfirmedTime(LocalDateTime.now());
        }

        if (TempLimitStatus.ACTIVE.name().equalsIgnoreCase(quota.getTempStatus())) {
            creditQuotaMapper.updateTempLimit(quotaId, BigDecimal.ZERO, quota.getTempExpireDate(),
                    TempLimitStatus.CANCELLED.name(), actor);
            quota.setTempLimitAmt(BigDecimal.ZERO);
            quota.setTempStatus(TempLimitStatus.CANCELLED.name());
            quota.setUpdatedBy(actor);
            quota.setUpdatedTime(LocalDateTime.now());
        }

        log.info("临时额度撤销已持久化: quotaId={}, operator={}, reason={}", quotaId, actor, reason);
        TempLimitRecord record = latest != null ? buildRecordFromAction(latest, quota) : buildRecordFromQuota(quota);
        if (record != null) {
            record.setTempStatus(TempLimitStatus.CANCELLED);
            record.setTempLimitAmt(BigDecimal.ZERO);
            record.setEffectiveLimitAmt(resolveBaseLimit(quota));
            record.setReason(reason != null ? reason : record.getReason());
            record.setUpdatedTime(LocalDateTime.now());
        }
        return record;
    }

    /**
     * 计算指定日期的有效限额：有效期内为 基础限额 + temp_limit_amt，否则仅基础限额。
     */
    public BigDecimal getEffectiveLimit(Long quotaId, LocalDate asOfDate) {
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        if (quota == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 目标额度不存在 quotaId=" + quotaId);
        }
        BigDecimal baseLimit = resolveBaseLimit(quota);
        TempLimitRecord active = getLatestRecord(quotaId);
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        if (active != null
                && active.getTempStatus() == TempLimitStatus.ACTIVE
                && active.getExpireDate() != null
                && (active.getEffectiveDate() == null || !effectiveDate.isBefore(active.getEffectiveDate()))
                && !effectiveDate.isAfter(active.getExpireDate())) {
            return baseLimit.add(safe(active.getTempLimitAmt()));
        }
        return baseLimit;
    }

    /**
     * 定时到期扫描入口（默认每日 00:15 执行）。
     */
    @Scheduled(cron = "${uqms.temp-limit.expire-cron:0 15 0 * * ?}")
    public void scheduledExpireScan() {
        List<TempLimitRecord> expired = scanAndExpireTempLimits(LocalDate.now());
        if (!expired.isEmpty()) {
            log.info("临时额度到期扫描完成: expiredCount={}", expired.size());
        }
    }

    /**
     * 到期扫描核心逻辑（从 DB 直接查询 temp_status=ACTIVE 且 temp_expire_date &lt; today 的记录）：
     * 清零可用临时额并置 temp_status=EXPIRED；
     * 若存量占用已超基础额，绝不动存量，只停新增（挂 TEMP_EXPIRED 锁），允许还款。
     */
    public List<TempLimitRecord> scanAndExpireTempLimits(LocalDate today) {
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        List<CreditQuota> candidates = creditQuotaMapper.selectByTempStatusAndExpireBefore(
                TempLimitStatus.ACTIVE.name(), effectiveToday);
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }

        List<TempLimitRecord> expiredList = new ArrayList<>();
        for (CreditQuota quota : candidates) {
            if (quota == null || quota.getQuotaId() == null) {
                continue;
            }
            Long quotaId = quota.getQuotaId();
            BigDecimal baseLimit = resolveBaseLimit(quota);
            BigDecimal currentOccupied = resolveOccupied(quota);
            ApprovalAction latestAction = findLatestAction(quotaId);
            String tempLimitId = resolveTempLimitId(latestAction, quotaId);

            // 持久化清零可用临时额并置 EXPIRED
            creditQuotaMapper.updateTempLimit(quotaId, BigDecimal.ZERO, quota.getTempExpireDate(),
                    TempLimitStatus.EXPIRED.name(), "SYSTEM_TEMP_LIMIT_JOB");
            quota.setTempLimitAmt(BigDecimal.ZERO);
            quota.setTempStatus(TempLimitStatus.EXPIRED.name());
            quota.setUpdatedBy("SYSTEM_TEMP_LIMIT_JOB");
            quota.setUpdatedTime(LocalDateTime.now());

            TempLimitRecord record = latestAction != null
                    ? buildRecordFromAction(latestAction, quota)
                    : buildRecordFromQuota(quota);
            if (record == null) {
                record = new TempLimitRecord();
                record.setQuotaId(quotaId);
                record.setCustomerId(quota.getCustomerId());
            }
            record.setTempLimitId(tempLimitId);
            record.setTempLimitAmt(BigDecimal.ZERO);
            record.setBaseLimitAmt(baseLimit);
            record.setEffectiveLimitAmt(baseLimit);
            record.setExpireDate(quota.getTempExpireDate());
            record.setTempStatus(TempLimitStatus.EXPIRED);
            record.setUpdatedTime(quota.getUpdatedTime());

            // 存量超基础额：不动存量、挂 TEMP_EXPIRED 锁（仅停新增，允许还款）
            if (currentOccupied.compareTo(baseLimit) > 0) {
                BigDecimal overBase = currentOccupied.subtract(baseLimit);
                record.setOverBaseAmt(overBase);
                record.setLockAddedOnExpiry(true);
                attachTempExpiredLockIfAbsent(quotaId, tempLimitId, overBase);
            } else {
                record.setOverBaseAmt(BigDecimal.ZERO);
                record.setLockAddedOnExpiry(false);
            }
            log.info("临时额度已到期回退: quotaId={}, tempLimitId={}, baseLimit={}, occupied={}, overBase={}, locked={}",
                    quotaId, tempLimitId, baseLimit.toPlainString(), currentOccupied.toPlainString(),
                    record.getOverBaseAmt().toPlainString(), record.isLockAddedOnExpiry());
            expiredList.add(record);
        }
        return expiredList;
    }

    /**
     * 判断当前额度是否允许新增占用（复用 LockPolicy 解耦语义，TEMP_EXPIRED 锁只停新增不拦还款）。
     */
    public String checkOperationAllowed(Long quotaId, LockPolicy.OpKind opKind, LocalDate today) {
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        List<CreditNodeLock> activeLocks = creditNodeLockMapper.selectActiveByQuotaId(quotaId);
        return LockPolicy.checkAllowed(quota, activeLocks, opKind, today);
    }

    /**
     * 只读查询提前 30/7 天到期额度清单。
     */
    public List<ExpiringQuotaItem> getExpiringQuotas(int days, LocalDate today) {
        int windowDays = normalizeDays(days);
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        LocalDate deadline = effectiveToday.plusDays(windowDays);

        List<CreditQuota> all = creditQuotaMapper.selectAll();
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        List<ExpiringQuotaItem> items = new ArrayList<>();
        for (CreditQuota quota : all) {
            if (quota == null || quota.getExpireDate() == null) {
                continue;
            }
            String status = quota.getQuotaStatus() != null ? quota.getQuotaStatus().trim().toUpperCase() : "";
            if ("INACTIVE".equals(status) || "CANCELLED".equals(status)) {
                continue;
            }
            LocalDate expireDate = quota.getExpireDate().toLocalDate();
            if (expireDate.isBefore(effectiveToday) || expireDate.isAfter(deadline)) {
                continue;
            }
            long daysToExpire = ChronoUnit.DAYS.between(effectiveToday, expireDate);
            boolean hasActiveTemp = TempLimitStatus.ACTIVE.name().equalsIgnoreCase(quota.getTempStatus())
                    && safe(quota.getTempLimitAmt()).compareTo(BigDecimal.ZERO) > 0;
            if (!hasActiveTemp && (quota.getTempStatus() == null || STATUS_NONE.equalsIgnoreCase(quota.getTempStatus()))) {
                TempLimitRecord latest = getLatestRecord(quota.getQuotaId());
                hasActiveTemp = latest != null && latest.getTempStatus() == TempLimitStatus.ACTIVE;
            }

            ExpiringQuotaItem item = new ExpiringQuotaItem();
            item.setQuotaId(quota.getQuotaId());
            item.setCustomerId(quota.getCustomerId());
            item.setApprovalId(quota.getApprovalId());
            item.setQuotaType(quota.getQuotaType());
            item.setQuotaStatus(quota.getQuotaStatus());
            item.setExpireDate(expireDate);
            item.setDaysToExpire(daysToExpire);
            item.setWindowBucket(daysToExpire <= 7 ? "7D" : "30D");
            item.setTotalQuota(resolveBaseLimit(quota));
            item.setUsedQuota(resolveOccupied(quota));
            item.setAvailableQuota(quota.getAvailableExposure() != null
                    ? quota.getAvailableExposure()
                    : safe(quota.getAvailableQuota()));
            item.setHasTempLimit(hasActiveTemp);
            items.add(item);
        }
        items.sort(Comparator.comparingLong(ExpiringQuotaItem::getDaysToExpire)
                .thenComparing(ExpiringQuotaItem::getQuotaId, Comparator.nullsLast(Long::compareTo)));
        return items;
    }

    /**
     * 纯 DB 读取指定额度的最新临时额度记录（重启后与新实例读取完全一致）。
     */
    public TempLimitRecord getLatestRecord(Long quotaId) {
        if (quotaId == null) {
            return null;
        }
        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
        ApprovalAction latestAction = findLatestAction(quotaId);
        if (latestAction != null) {
            return buildRecordFromAction(latestAction, quota);
        }
        return quota != null ? buildRecordFromQuota(quota) : null;
    }

    private ApprovalAction findLatestAction(Long quotaId) {
        List<ApprovalAction> actions = approvalActionMapper.selectList(null, TARGET_TYPE_TEMP_LIMIT, quotaId);
        if (actions == null || actions.isEmpty()) {
            return null;
        }
        return actions.get(0);
    }

    private TempLimitRecord buildRecordFromAction(ApprovalAction action, CreditQuota quota) {
        Map<String, Object> payload = parsePayload(action.getPayloadJson());
        BigDecimal baseLimit = quota != null ? resolveBaseLimit(quota) : parseBaseLimit(action.getBeforeState());
        BigDecimal payloadAmt = safe(parseDecimal(payload.get("tempLimitAmt")));
        LocalDate effectiveDate = parseDate(payload.get("effectiveDate"));
        LocalDate payloadExpireDate = parseDate(payload.get("expireDate"));

        TempLimitRecord record = new TempLimitRecord();
        record.setTempLimitId(resolveTempLimitId(action, action.getTargetId()));
        record.setQuotaId(action.getTargetId());
        record.setCustomerId(quota != null ? quota.getCustomerId() : null);
        record.setBaseLimitAmt(baseLimit);
        record.setEffectiveDate(effectiveDate);
        record.setExpireDate(payloadExpireDate);
        record.setApprovalActionId(action.getActionId());
        record.setRequestedBy(action.getRequestedBy());
        record.setConfirmedBy(action.getConfirmedBy());
        record.setReason(action.getReason());
        record.setOverBaseAmt(BigDecimal.ZERO);
        record.setUpdatedTime(action.getConfirmedTime() != null ? action.getConfirmedTime() : action.getRequestedTime());

        TempLimitStatus dbQuotaStatus = quota != null ? parseTempStatus(quota.getTempStatus()) : null;
        String actionStatus = action.getStatus() != null ? action.getStatus().trim().toUpperCase() : "";

        if (dbQuotaStatus == TempLimitStatus.ACTIVE) {
            BigDecimal activeAmt = quota.getTempLimitAmt() != null ? quota.getTempLimitAmt() : payloadAmt;
            record.setTempStatus(TempLimitStatus.ACTIVE);
            record.setTempLimitAmt(activeAmt);
            record.setEffectiveLimitAmt(baseLimit.add(safe(activeAmt)));
            if (quota.getTempExpireDate() != null) {
                record.setExpireDate(quota.getTempExpireDate());
            }
            if (quota.getUpdatedTime() != null) {
                record.setUpdatedTime(quota.getUpdatedTime());
            }
        } else if (dbQuotaStatus == TempLimitStatus.EXPIRED || dbQuotaStatus == TempLimitStatus.CANCELLED) {
            record.setTempStatus(dbQuotaStatus);
            record.setTempLimitAmt(safe(quota.getTempLimitAmt()));
            record.setEffectiveLimitAmt(baseLimit);
            if (quota.getTempExpireDate() != null) {
                record.setExpireDate(quota.getTempExpireDate());
            }
            if (quota.getUpdatedTime() != null) {
                record.setUpdatedTime(quota.getUpdatedTime());
            }
        } else if (ApprovalActionStatus.CANCELLED.name().equals(actionStatus)) {
            record.setTempStatus(TempLimitStatus.CANCELLED);
            record.setTempLimitAmt(BigDecimal.ZERO);
            record.setEffectiveLimitAmt(baseLimit);
        } else if (ApprovalActionStatus.REJECTED.name().equals(actionStatus)) {
            record.setTempStatus(TempLimitStatus.CANCELLED);
            record.setTempLimitAmt(BigDecimal.ZERO);
            record.setEffectiveLimitAmt(baseLimit);
        } else {
            record.setTempStatus(TempLimitStatus.PENDING);
            record.setTempLimitAmt(payloadAmt);
            record.setEffectiveLimitAmt(baseLimit);
        }
        return record;
    }

    private TempLimitRecord buildRecordFromQuota(CreditQuota quota) {
        if (quota == null) {
            return null;
        }
        TempLimitStatus status = parseTempStatus(quota.getTempStatus());
        if (status == null) {
            return null;
        }
        BigDecimal baseLimit = resolveBaseLimit(quota);
        BigDecimal amt = safe(quota.getTempLimitAmt());
        TempLimitRecord record = new TempLimitRecord();
        record.setTempLimitId("TMP-Q" + quota.getQuotaId());
        record.setQuotaId(quota.getQuotaId());
        record.setCustomerId(quota.getCustomerId());
        record.setBaseLimitAmt(baseLimit);
        record.setTempLimitAmt(amt);
        record.setEffectiveLimitAmt(status == TempLimitStatus.ACTIVE ? baseLimit.add(amt) : baseLimit);
        record.setExpireDate(quota.getTempExpireDate());
        record.setTempStatus(status);
        record.setOverBaseAmt(BigDecimal.ZERO);
        record.setUpdatedTime(quota.getUpdatedTime());
        return record;
    }

    private void attachTempExpiredLockIfAbsent(Long quotaId, String tempLimitId, BigDecimal overBaseAmt) {
        List<CreditNodeLock> existing = creditNodeLockMapper.selectActiveByQuotaIdSourceAndRef(
                quotaId, LOCK_SOURCE_TEMP_EXPIRED, tempLimitId);
        if (existing != null && !existing.isEmpty()) {
            return;
        }
        CreditNodeLock lock = new CreditNodeLock();
        lock.setQuotaId(quotaId);
        lock.setLockSource(LOCK_SOURCE_TEMP_EXPIRED);
        lock.setLockScope(LOCK_SCOPE_NEW_OCCUPY);
        lock.setLockStatus(LOCK_STATUS_ACTIVE);
        lock.setSourceRefNo(tempLimitId);
        lock.setLockReason("临时额度到期后存量超基础额 " + overBaseAmt.toPlainString() + " 元，只停新增、允许还款");
        lock.setLockedBy("SYSTEM_TEMP_LIMIT_JOB");
        lock.setLockedTime(LocalDateTime.now());
        creditNodeLockMapper.insert(lock);
    }

    private String resolveTempLimitId(ApprovalAction action, Long quotaId) {
        if (action != null) {
            Object id = parsePayload(action.getPayloadJson()).get("tempLimitId");
            if (id != null && !String.valueOf(id).isBlank()) {
                return String.valueOf(id).trim();
            }
            if (action.getActionId() != null) {
                return "TMP-A" + action.getActionId();
            }
        }
        return "TMP-Q" + quotaId;
    }

    private TempLimitStatus parseTempStatus(String raw) {
        if (raw == null || raw.isBlank() || STATUS_NONE.equalsIgnoreCase(raw.trim())) {
            return null;
        }
        try {
            return TempLimitStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Map<String, Object> parsePayload(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return JSON.readValue(payloadJson, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("解析临时额度 payload_json 失败: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return JSON.writeValueAsString(payload);
        } catch (Exception e) {
            throw new IllegalStateException("序列化临时额度 payload 失败", e);
        }
    }

    private BigDecimal parseBaseLimit(String beforeState) {
        if (beforeState == null || !beforeState.startsWith("baseLimit=")) {
            return BigDecimal.ZERO;
        }
        return safe(parseDecimal(beforeState.substring("baseLimit=".length()).trim()));
    }

    private BigDecimal parseDecimal(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDate parseDate(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(String.valueOf(value).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private int normalizeDays(int days) {
        if (days <= 0) {
            return 30;
        }
        if (days <= 7) {
            return 7;
        }
        return Math.min(days, 30);
    }

    private BigDecimal resolveBaseLimit(CreditQuota quota) {
        if (quota.getExposureLimitAmt() != null) {
            return quota.getExposureLimitAmt();
        }
        return safe(quota.getTotalQuota());
    }

    private BigDecimal resolveOccupied(CreditQuota quota) {
        if (quota.getExposureOccupied() != null) {
            return quota.getExposureOccupied();
        }
        return safe(quota.getUsedQuota());
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }
}
