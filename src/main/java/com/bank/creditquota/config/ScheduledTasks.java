package com.bank.creditquota.config;

import com.bank.creditquota.service.MaintenanceService;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * 定时任务：
 * 1) 定期释放超时预占（复用 app.preoccupy.ttl-hours 与可配置 check-interval-ms，带防重分布式锁避免多实例重复释放）
 * 2) 每日凌晨额度失效 + 风险巡检 + 使用率巡检
 * app.scheduling.enabled=false 可整体关闭。
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ScheduledTasks {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTasks.class);
    static final String PRE_OCCUPY_EXPIRE_LOCK_KEY = "uqms:job:release-expired-preoccupies";

    private final MaintenanceService maintenanceService;
    private final RedissonClient redissonClient;

    @Value("${app.preoccupy.ttl-hours:24}")
    private int preOccupyTtlHours;

    @Value("${app.usage-rate.threshold:0.8}")
    private double usageRateThreshold;

    @Autowired
    public ScheduledTasks(MaintenanceService maintenanceService,
                          @Autowired(required = false) RedissonClient redissonClient) {
        this.maintenanceService = maintenanceService;
        this.redissonClient = redissonClient;
    }

    /** 兼容旧单参构造 */
    public ScheduledTasks(MaintenanceService maintenanceService) {
        this(maintenanceService, null);
    }

    @Scheduled(fixedDelayString = "${app.preoccupy.check-interval-ms:3600000}", initialDelay = 60000)
    public void releaseExpiredPreOccupies() {
        RLock lock = null;
        boolean locked = false;
        try {
            if (redissonClient != null) {
                lock = redissonClient.getLock(PRE_OCCUPY_EXPIRE_LOCK_KEY);
                // 轻量防重分布式锁：启用 watchdog（不写死 leaseTime），抢不到立即跳过
                locked = lock.tryLock(0, TimeUnit.SECONDS);
                if (!locked) {
                    log.debug("定时任务：未获取到防重锁，跳过本轮超时预占释放");
                    return;
                }
            }
            int count = maintenanceService.releaseExpiredPreOccupies(preOccupyTtlHours);
            if (count > 0) {
                log.info("定时任务：释放超时预占 {} 笔 (ttlHours={})", count, preOccupyTtlHours);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("释放超时预占任务获取锁被中断");
        } catch (Exception e) {
            log.error("释放超时预占任务失败", e);
        } finally {
            if (locked && lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Scheduled(cron = "${app.patrol.cron:0 30 1 * * ?}")
    public void dailyPatrol() {
        try {
            int expired = maintenanceService.expireOverdueQuotas();
            int riskExceeded = maintenanceService.patrolRiskIndexes();
            int usageWarnings = maintenanceService.patrolUsageRate(usageRateThreshold);
            log.info("每日巡检：过期额度 {} 条，超限指标 {} 条，使用率预警 {} 条", expired, riskExceeded, usageWarnings);
        } catch (Exception e) {
            log.error("每日巡检任务失败", e);
        }
    }
}
