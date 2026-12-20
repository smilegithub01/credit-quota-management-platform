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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 临时额度生命周期服务与提前 30/7 天到期清单服务（阶段 B2-2）。
 * <ul>
 *     <li>有效期内可用限额 = 基础额度 + temp_limit_amt。</li>
 *     <li>增额走 t_approval_action Maker-Checker（target_type=TEMP_LIMIT）。</li>
 *     <li>到期扫描清零可用临时额并置 temp_status=EXPIRED；若存量已超基础额，
 *         不动存量、只停新增（挂 TEMP_EXPIRED 锁）、允许还款。</li>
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

    private final CreditQuotaMapper creditQuotaMapper;
    private final ApprovalActionMapper approvalActionMapper;
    private final CreditNodeLockMapper creditNodeLockMapper;

    private final Map<String, TempLimitRecord> recordsById = new ConcurrentHashMap<>();
    private final Map<Long, String> latestIdByQuota = new ConcurrentHashMap<>();
    private final Map<Long, String> idByActionId = new ConcurrentHashMap<>();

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

        ApprovalAction action = new ApprovalAction();
        action.setTargetType(TARGET_TYPE_TEMP_LIMIT);
        action.setTargetId(quota.getQuotaId());
        action.setAction(ACTION_INCREASE);
        action.setStatus(ApprovalActionStatus.PENDING.name());
        action.setExpectedVersion(quota.getVersion() != null ? quota.getVersion() : 0);
        action.setBeforeState("baseLimit=" + baseLimit.toPlainString());
        action.setPayloadJson("{\"tempLimitId\":\"" + tempLimitId
                + "\",\"tempLimitAmt\":" + request.getTempLimitAmt().toPlainString()
                + ",\"effectiveDate\":\"" + request.getEffectiveDate()
                + "\",\"expireDate\":\"" + request.getExpireDate() + "\"}");
        action.setReason(request.getReason());
        action.setRequestedBy(requestedBy);
        action.setRequestedTime(LocalDateTime.now());
        approvalActionMapper.insert(action);

        TempLimitRecord record = new TempLimitRecord();
        record.setTempLimitId(tempLimitId);
        record.setQuotaId(quota.getQuotaId());
        record.setCustomerId(quota.getCustomerId());
        record.setBaseLimitAmt(baseLimit);
        record.setTempLimitAmt(request.getTempLimitAmt());
        record.setEffectiveLimitAmt(baseLimit); // 待复核通过后才计入有效限额
        record.setEffectiveDate(request.getEffectiveDate());
        record.setExpireDate(request.getExpireDate());
        record.setTempStatus(TempLimitStatus.PENDING);
        record.setApprovalActionId(action.getActionId());
        record.setRequestedBy(requestedBy);
        record.setReason(request.getReason());
        record.setOverBaseAmt(BigDecimal.ZERO);
        record.setUpdatedTime(LocalDateTime.now());

        recordsById.put(tempLimitId, record);
        latestIdByQuota.put(quota.getQuotaId(), tempLimitId);
        if (action.getActionId() != null) {
            idByActionId.put(action.getActionId(), tempLimitId);
        }
        return copyOf(record);
    }

    /**
     * 在 Maker-Checker 复核通过（status=APPROVED 且 requestedBy != confirmedBy）后生效临时额度。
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
        String tempLimitId = idByActionId.get(actionId);
        if (tempLimitId == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 未找到关联临时额度申请 actionId=" + actionId);
        }
        TempLimitRecord record = recordsById.get(tempLimitId);
        if (record == null) {
            throw new IllegalStateException(UqmsErrorCode.B002.getCode() + ": 临时额度记录不存在 id=" + tempLimitId);
        }
        record.setTempStatus(TempLimitStatus.ACTIVE);
        record.setConfirmedBy(action.getConfirmedBy());
        record.setEffectiveLimitAmt(safe(record.getBaseLimitAmt()).add(safe(record.getTempLimitAmt())));
        record.setUpdatedTime(LocalDateTime.now());
        return copyOf(record);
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
                && active.getEffectiveDate() != null
                && active.getExpireDate() != null
                && !effectiveDate.isBefore(active.getEffectiveDate())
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
     * 到期扫描核心逻辑：
     * 清零可用临时额并置 temp_status=EXPIRED；
     * 若存量占用已超基础额，绝不动存量，只停新增（挂 TEMP_EXPIRED 锁），允许还款。
     */
    public List<TempLimitRecord> scanAndExpireTempLimits(LocalDate today) {
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        List<TempLimitRecord> expiredList = new ArrayList<>();
        for (TempLimitRecord record : recordsById.values()) {
            if (record.getTempStatus() != TempLimitStatus.ACTIVE) {
                continue;
            }
            if (record.getExpireDate() == null || !record.getExpireDate().isBefore(effectiveToday)) {
                continue;
            }
            CreditQuota quota = creditQuotaMapper.selectById(record.getQuotaId());
            BigDecimal baseLimit = quota != null ? resolveBaseLimit(quota) : safe(record.getBaseLimitAmt());
            BigDecimal currentOccupied = quota != null ? resolveOccupied(quota) : BigDecimal.ZERO;

            // 清零可用临时额，置 EXPIRED
            record.setTempLimitAmt(BigDecimal.ZERO);
            record.setBaseLimitAmt(baseLimit);
            record.setEffectiveLimitAmt(baseLimit);
            record.setTempStatus(TempLimitStatus.EXPIRED);
            record.setUpdatedTime(LocalDateTime.now());

            // 存量超基础额：不动存量、挂 TEMP_EXPIRED 锁（仅停新增，允许还款）
            if (currentOccupied.compareTo(baseLimit) > 0) {
                BigDecimal overBase = currentOccupied.subtract(baseLimit);
                record.setOverBaseAmt(overBase);
                record.setLockAddedOnExpiry(true);
                attachTempExpiredLockIfAbsent(record.getQuotaId(), record.getTempLimitId(), overBase);
            } else {
                record.setOverBaseAmt(BigDecimal.ZERO);
                record.setLockAddedOnExpiry(false);
            }
            expiredList.add(copyOf(record));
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
            TempLimitRecord temp = getLatestRecord(quota.getQuotaId());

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
            item.setHasTempLimit(temp != null && temp.getTempStatus() == TempLimitStatus.ACTIVE);
            items.add(item);
        }
        items.sort(Comparator.comparingLong(ExpiringQuotaItem::getDaysToExpire)
                .thenComparing(ExpiringQuotaItem::getQuotaId, Comparator.nullsLast(Long::compareTo)));
        return items;
    }

    public TempLimitRecord getLatestRecord(Long quotaId) {
        if (quotaId == null) {
            return null;
        }
        String id = latestIdByQuota.get(quotaId);
        return id != null ? copyOf(recordsById.get(id)) : null;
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

    private TempLimitRecord copyOf(TempLimitRecord src) {
        if (src == null) {
            return null;
        }
        TempLimitRecord dst = new TempLimitRecord();
        dst.setTempLimitId(src.getTempLimitId());
        dst.setQuotaId(src.getQuotaId());
        dst.setCustomerId(src.getCustomerId());
        dst.setBaseLimitAmt(src.getBaseLimitAmt());
        dst.setTempLimitAmt(src.getTempLimitAmt());
        dst.setEffectiveLimitAmt(src.getEffectiveLimitAmt());
        dst.setEffectiveDate(src.getEffectiveDate());
        dst.setExpireDate(src.getExpireDate());
        dst.setTempStatus(src.getTempStatus());
        dst.setApprovalActionId(src.getApprovalActionId());
        dst.setRequestedBy(src.getRequestedBy());
        dst.setConfirmedBy(src.getConfirmedBy());
        dst.setReason(src.getReason());
        dst.setLockAddedOnExpiry(src.isLockAddedOnExpiry());
        dst.setOverBaseAmt(src.getOverBaseAmt());
        dst.setUpdatedTime(src.getUpdatedTime());
        return dst;
    }
}
