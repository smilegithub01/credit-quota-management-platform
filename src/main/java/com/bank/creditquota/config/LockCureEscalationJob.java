package com.bank.creditquota.config;

import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditNodeLockMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 阶段 B2 · B2-3：{@code cure_deadline} 宽限期超期定时升级扫描任务。
 * <p>
 * 每日扫描 {@code t_credit_node_lock} 中 {@code lock_status='ACTIVE'} 且 {@code cure_deadline < today} 的锁记录，
 * 自动将其作用域升级为 {@code ALL_OUTFLOW}（硬锁/阻断续作）并生成高风险预警记录。
 */
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class LockCureEscalationJob {

    private static final Logger log = LoggerFactory.getLogger(LockCureEscalationJob.class);
    static final String LOCK_KEY = "uqms:job:lock-cure-escalation";
    public static final String ESCALATED_SCOPE = "ALL_OUTFLOW";

    private final CreditNodeLockMapper creditNodeLockMapper;
    private final CreditQuotaMapper creditQuotaMapper;
    private final RiskWarningMapper riskWarningMapper;
    private final RedissonClient redissonClient;

    @Autowired
    public LockCureEscalationJob(CreditNodeLockMapper creditNodeLockMapper,
                                 @Autowired(required = false) CreditQuotaMapper creditQuotaMapper,
                                 @Autowired(required = false) RiskWarningMapper riskWarningMapper,
                                 @Autowired(required = false) RedissonClient redissonClient) {
        this.creditNodeLockMapper = creditNodeLockMapper;
        this.creditQuotaMapper = creditQuotaMapper;
        this.riskWarningMapper = riskWarningMapper;
        this.redissonClient = redissonClient;
    }

    @Scheduled(cron = "${app.lock-cure.cron:0 0 2 * * ?}")
    public void scheduledEscalate() {
        RLock lock = null;
        boolean locked = false;
        try {
            if (redissonClient != null) {
                lock = redissonClient.getLock(LOCK_KEY);
                locked = lock.tryLock(0, TimeUnit.SECONDS);
                if (!locked) {
                    log.debug("cure_deadline 升级任务：未获取到防重锁，跳过本轮扫描");
                    return;
                }
            }
            int escalated = escalateExpiredLocks(LocalDate.now());
            if (escalated > 0) {
                log.warn("cure_deadline 升级任务：已将 {} 条超期锁升级为 {} 硬锁并产出告警", escalated, ESCALATED_SCOPE);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("cure_deadline 升级任务获取锁被中断");
        } catch (Exception e) {
            log.error("cure_deadline 升级任务执行失败", e);
        } finally {
            if (locked && lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 扫描指定基准日期 {@code asOfDate} 之前已超期且未解除的锁记录，升级为 {@code ALL_OUTFLOW} 硬锁并写入预警。
     *
     * @return 实际执行升级的锁记录条数
     */
    public int escalateExpiredLocks(LocalDate asOfDate) {
        LocalDate effectiveDate = asOfDate != null ? asOfDate : LocalDate.now();
        List<CreditNodeLock> expiredLocks = creditNodeLockMapper.selectExpiredActiveLocks(effectiveDate);
        if (expiredLocks == null || expiredLocks.isEmpty()) {
            return 0;
        }
        int escalatedCount = 0;
        for (CreditNodeLock nodeLock : expiredLocks) {
            if (nodeLock == null || nodeLock.getLockId() == null) {
                continue;
            }
            // 已升级为 ALL_OUTFLOW / ALL 的锁跳过重复升级与告警
            String curScope = nodeLock.getLockScope() == null ? "" : nodeLock.getLockScope().trim().toUpperCase();
            if (ESCALATED_SCOPE.equals(curScope) || "ALL".equals(curScope)) {
                continue;
            }

            String reason = "宽限期(" + nodeLock.getCureDeadline() + ")已超期，自动升级为硬锁阻断续作";
            creditNodeLockMapper.escalateLockScope(nodeLock.getLockId(), ESCALATED_SCOPE, reason);
            escalatedCount++;

            if (riskWarningMapper != null) {
                CreditQuota quota = creditQuotaMapper != null && nodeLock.getQuotaId() != null
                        ? creditQuotaMapper.selectById(nodeLock.getQuotaId())
                        : null;
                RiskWarning warning = new RiskWarning();
                warning.setCustomerId(quota != null ? quota.getCustomerId() : null);
                warning.setWarningType("LOCK_CURE_EXPIRED");
                warning.setWarningCode("UQMS-WARN-CURE-" + nodeLock.getLockId());
                warning.setWarningTitle("额度宽限期超期升级硬锁");
                warning.setWarningContent("quotaId=" + nodeLock.getQuotaId()
                        + ", lockId=" + nodeLock.getLockId()
                        + ", source=" + nodeLock.getLockSource()
                        + ", cureDeadline=" + nodeLock.getCureDeadline()
                        + "；已升级为 " + ESCALATED_SCOPE + " 阻断续作。");
                warning.setRiskLevel("HIGH");
                warning.setWarningStatus("PENDING");
                warning.setWarningDate(LocalDateTime.now());
                warning.setCreatedBy("LOCK_CURE_JOB");
                warning.setCreatedTime(LocalDateTime.now());
                warning.setUpdatedTime(LocalDateTime.now());
                riskWarningMapper.insert(warning);
            }
        }
        return escalatedCount;
    }
}
