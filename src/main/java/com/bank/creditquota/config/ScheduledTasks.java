package com.bank.creditquota.config;

import com.bank.creditquota.service.MaintenanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时任务：
 * 1) 每小时释放超时预占
 * 2) 每日凌晨额度失效 + 风险巡检 + 使用率巡检
 * app.scheduling.enabled=false 可整体关闭。
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ScheduledTasks {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTasks.class);

    private final MaintenanceService maintenanceService;

    @Value("${app.preoccupy.ttl-hours:24}")
    private int preOccupyTtlHours;

    @Value("${app.usage-rate.threshold:0.8}")
    private double usageRateThreshold;

    public ScheduledTasks(MaintenanceService maintenanceService) {
        this.maintenanceService = maintenanceService;
    }

    @Scheduled(fixedDelayString = "${app.preoccupy.check-interval-ms:3600000}", initialDelay = 60000)
    public void releaseExpiredPreOccupies() {
        try {
            int count = maintenanceService.releaseExpiredPreOccupies(preOccupyTtlHours);
            if (count > 0) {
                log.info("定时任务：释放超时预占 {} 笔", count);
            }
        } catch (Exception e) {
            log.error("释放超时预占任务失败", e);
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
