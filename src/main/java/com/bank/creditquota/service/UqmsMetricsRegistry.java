package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 阶段 C · C-3：UQMS 核心运维与风控监控指标注册中心（只读汇总 + 告警判定阈值）。
 * 覆盖：
 * <ul>
 *     <li>Redis 锁降级次数</li>
 *     <li>{@code over_limit_amt > 0} 笔数</li>
 *     <li>{@code RECON_BREAK} 未清数</li>
 *     <li>超期预占数</li>
 *     <li>{@code cure_deadline} 逾期数</li>
 * </ul>
 */
@Component
public class UqmsMetricsRegistry {

    private static final Set<String> CLOSED_WARNING_STATUSES = Set.of("RESOLVED", "CLOSED", "HANDLED", "IGNORED");

    private final AtomicLong redisLockFallbackCount = new AtomicLong(0L);

    private final CreditQuotaMapper creditQuotaMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final CreditNodeLockMapper creditNodeLockMapper;
    private final CreditOccupancyMapper creditOccupancyMapper;

    @Value("${uqms.ops.alert.redis-fallback-threshold:5}")
    private long redisFallbackThreshold = 5L;

    @Value("${uqms.ops.alert.over-limit-threshold:0}")
    private long overLimitThreshold = 0L;

    @Value("${uqms.ops.alert.recon-break-threshold:0}")
    private long reconBreakThreshold = 0L;

    @Value("${uqms.ops.alert.overdue-reservation-threshold:0}")
    private long overdueReservationThreshold = 0L;

    @Value("${uqms.ops.alert.cure-overdue-threshold:0}")
    private long cureOverdueThreshold = 0L;

    @Autowired
    public UqmsMetricsRegistry(@Autowired(required = false) CreditQuotaMapper creditQuotaMapper,
                               @Autowired(required = false) RiskWarningMapper riskWarningMapper,
                               @Autowired(required = false) CreditNodeLockMapper creditNodeLockMapper,
                               @Autowired(required = false) CreditOccupancyMapper creditOccupancyMapper) {
        this.creditQuotaMapper = creditQuotaMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.creditNodeLockMapper = creditNodeLockMapper;
        this.creditOccupancyMapper = creditOccupancyMapper;
    }

    public long recordRedisLockFallback() {
        return redisLockFallbackCount.incrementAndGet();
    }

    public long getRedisLockFallbackCount() {
        return redisLockFallbackCount.get();
    }

    public void resetCounters() {
        redisLockFallbackCount.set(0L);
    }

    public void setAlertThresholds(long redisFallbackThreshold,
                                   long overLimitThreshold,
                                   long reconBreakThreshold,
                                   long overdueReservationThreshold,
                                   long cureOverdueThreshold) {
        this.redisFallbackThreshold = redisFallbackThreshold;
        this.overLimitThreshold = overLimitThreshold;
        this.reconBreakThreshold = reconBreakThreshold;
        this.overdueReservationThreshold = overdueReservationThreshold;
        this.cureOverdueThreshold = cureOverdueThreshold;
    }

    /**
     * 采集当前运维与风控只读指标快照，并基于阈值生成告警列表。
     */
    public MetricsSnapshot snapshot(LocalDate asOfDate, LocalDateTime asOfTime) {
        LocalDate date = asOfDate != null ? asOfDate : LocalDate.now();
        LocalDateTime now = asOfTime != null ? asOfTime : LocalDateTime.now();

        long fallbackCount = redisLockFallbackCount.get();
        long overLimitCount = countOverLimitQuotas();
        long openReconBreakCount = countOpenReconBreaks();
        long overdueReservationCount = countOverdueReservations(now);
        long cureOverdueCount = countOverdueCureLocks(date);

        Map<String, Long> thresholds = new LinkedHashMap<>();
        thresholds.put("redisLockFallbackCount", redisFallbackThreshold);
        thresholds.put("overLimitQuotaCount", overLimitThreshold);
        thresholds.put("openReconBreakCount", reconBreakThreshold);
        thresholds.put("overdueReservationCount", overdueReservationThreshold);
        thresholds.put("cureDeadlineOverdueCount", cureOverdueThreshold);

        List<String> alerts = new ArrayList<>();
        if (fallbackCount > redisFallbackThreshold) {
            alerts.add("REDIS_LOCK_FALLBACK_HIGH: count=" + fallbackCount + " > threshold=" + redisFallbackThreshold);
        }
        if (overLimitCount > overLimitThreshold) {
            alerts.add("OVER_LIMIT_ACTIVE: count=" + overLimitCount + " > threshold=" + overLimitThreshold);
        }
        if (openReconBreakCount > reconBreakThreshold) {
            alerts.add("RECON_BREAK_OPEN: count=" + openReconBreakCount + " > threshold=" + reconBreakThreshold);
        }
        if (overdueReservationCount > overdueReservationThreshold) {
            alerts.add("OVERDUE_RESERVATION_ACTIVE: count=" + overdueReservationCount + " > threshold=" + overdueReservationThreshold);
        }
        if (cureOverdueCount > cureOverdueThreshold) {
            alerts.add("CURE_DEADLINE_OVERDUE: count=" + cureOverdueCount + " > threshold=" + cureOverdueThreshold);
        }

        String status = alerts.isEmpty() ? "UP" : "DEGRADED";
        return new MetricsSnapshot(
                status,
                fallbackCount,
                overLimitCount,
                openReconBreakCount,
                overdueReservationCount,
                cureOverdueCount,
                thresholds,
                alerts,
                now
        );
    }

    private long countOverLimitQuotas() {
        if (creditQuotaMapper == null) {
            return 0L;
        }
        List<CreditQuota> quotas = creditQuotaMapper.selectAll();
        if (quotas == null || quotas.isEmpty()) {
            return 0L;
        }
        return quotas.stream()
                .filter(q -> q != null && q.getOverLimitAmt() != null
                        && q.getOverLimitAmt().compareTo(BigDecimal.ZERO) > 0)
                .count();
    }

    private long countOpenReconBreaks() {
        if (riskWarningMapper == null) {
            return 0L;
        }
        List<RiskWarning> warnings = riskWarningMapper.selectAll();
        if (warnings == null || warnings.isEmpty()) {
            return 0L;
        }
        return warnings.stream()
                .filter(w -> w != null
                        && ReservationFsmService.ALERT_RECON_BREAK.equalsIgnoreCase(w.getWarningCode())
                        && (w.getWarningStatus() == null
                        || !CLOSED_WARNING_STATUSES.contains(w.getWarningStatus().trim().toUpperCase())))
                .count();
    }

    private long countOverdueReservations(LocalDateTime now) {
        if (creditOccupancyMapper == null) {
            return 0L;
        }
        List<CreditOccupancy> expired = creditOccupancyMapper.selectExpiredPreOccupies(now);
        return expired == null ? 0L : expired.size();
    }

    private long countOverdueCureLocks(LocalDate asOfDate) {
        if (creditNodeLockMapper == null) {
            return 0L;
        }
        List<CreditNodeLock> locks = creditNodeLockMapper.selectExpiredActiveLocks(asOfDate);
        return locks == null ? 0L : locks.size();
    }

    /** 只读监控指标快照 */
    public record MetricsSnapshot(
            String status,
            long redisLockFallbackCount,
            long overLimitQuotaCount,
            long openReconBreakCount,
            long overdueReservationCount,
            long cureDeadlineOverdueCount,
            Map<String, Long> alertThresholds,
            List<String> alerts,
            LocalDateTime capturedAt
    ) {
    }
}
