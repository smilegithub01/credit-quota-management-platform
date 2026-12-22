package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.service.DataVersionService;
import com.bank.creditquota.service.UqmsMetricsRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 阶段 C · C-3：外部备份健康位与监控告警指标控制器。
 * <ul>
 *     <li>{@code GET /api/v1/ops/health/backup}：检查最近外部备份时间戳与新鲜度阈值（不暴露任何敏感连接串）；</li>
 *     <li>{@code GET /api/v1/ops/metrics}：输出核心运维指标只读汇总与告警判定阈值。</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/ops")
public class OpsHealthController {

    private final UqmsMetricsRegistry metricsRegistry;
    private DataVersionService dataVersionService;

    @Autowired(required = false)
    public void setDataVersionService(DataVersionService dataVersionService) {
        this.dataVersionService = dataVersionService;
    }

    @Value("${uqms.ops.backup-max-age-hours:26}")
    private long backupMaxAgeHours = 26L;

    @Value("${uqms.ops.last-backup-time:}")
    private String lastBackupTimeRaw = "";

    @Autowired
    public OpsHealthController(UqmsMetricsRegistry metricsRegistry) {
        this.metricsRegistry = metricsRegistry;
    }

    public OpsHealthController(UqmsMetricsRegistry metricsRegistry,
                               long backupMaxAgeHours,
                               String lastBackupTimeRaw) {
        this.metricsRegistry = metricsRegistry;
        this.backupMaxAgeHours = backupMaxAgeHours;
        this.lastBackupTimeRaw = lastBackupTimeRaw;
    }

    public void setBackupConfig(long backupMaxAgeHours, String lastBackupTimeRaw) {
        this.backupMaxAgeHours = backupMaxAgeHours;
        this.lastBackupTimeRaw = lastBackupTimeRaw;
    }

    /**
     * 外部备份健康位检查：
     * - 未配置或无法解析最近备份时间戳 -> {@code DOWN}（HTTP 503）
     * - 备份年龄超过 {@code uqms.ops.backup-max-age-hours} -> {@code DEGRADED}（HTTP 503）
     * - 备份新鲜 -> {@code UP}（HTTP 200）
     */
    @GetMapping("/health/backup")
    public ResponseEntity<ApiResponse<Map<String, Object>>> backupHealth() {
        return checkBackupHealth(Instant.now());
    }

    public ResponseEntity<ApiResponse<Map<String, Object>>> checkBackupHealth(Instant now) {
        Instant current = now != null ? now : Instant.now();
        long thresholdHours = backupMaxAgeHours > 0 ? backupMaxAgeHours : 26L;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("maxAgeHours", thresholdHours);
        payload.put("checkedAt", current.toString());

        Instant lastBackup = parseBackupTimestamp(lastBackupTimeRaw);
        if (lastBackup == null) {
            payload.put("status", "DOWN");
            payload.put("alert", true);
            payload.put("lastBackupTime", null);
            payload.put("ageHours", null);
            payload.put("message", (lastBackupTimeRaw == null || lastBackupTimeRaw.isBlank())
                    ? "缺失最近外部备份时间戳配置"
                    : "最近外部备份时间戳格式无法解析");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiResponse<>(HttpStatus.SERVICE_UNAVAILABLE.value(), "BACKUP_UNAVAILABLE", payload));
        }

        long ageMinutes = Math.max(0L, Duration.between(lastBackup, current).toMinutes());
        double ageHours = Math.round((ageMinutes / 60.0) * 100.0) / 100.0;
        payload.put("lastBackupTime", lastBackup.toString());
        payload.put("ageHours", ageHours);

        if (ageMinutes > thresholdHours * 60L) {
            payload.put("status", "DEGRADED");
            payload.put("alert", true);
            payload.put("message", "外部备份已超过阈值 " + thresholdHours + " 小时，请立即排查备份任务");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiResponse<>(HttpStatus.SERVICE_UNAVAILABLE.value(), "BACKUP_STALE", payload));
        }

        payload.put("status", "UP");
        payload.put("alert", false);
        payload.put("message", "外部备份处于健康新鲜窗口内");
        return ResponseEntity.ok(ApiResponse.ok(payload));
    }

    /**
     * 核心运维与风控告警指标只读汇总。
     */
    @GetMapping("/metrics")
    public ResponseEntity<ApiResponse<UqmsMetricsRegistry.MetricsSnapshot>> opsMetrics() {
        UqmsMetricsRegistry.MetricsSnapshot snapshot = metricsRegistry.snapshot(LocalDate.now(), LocalDateTime.now());
        return ResponseEntity.ok(ApiResponse.ok(snapshot));
    }

    /**
     * 数据集版本与最近写入审计元信息（拿不到的字段返回 null，绝不编造）。
     */
    @GetMapping("/data-version")
    public ResponseEntity<ApiResponse<Map<String, Object>>> dataVersion() {
        Map<String, Object> payload = dataVersionService != null
                ? dataVersionService.getMetadata()
                : new LinkedHashMap<>();
        if (dataVersionService == null) {
            payload.put("dataVersion", null);
            payload.put("generatedAt", null);
            payload.put("formulaVersion", com.bank.creditquota.service.QuotaBalanceCalculator.FORMULA_VERSION);
            payload.put("demoWriteEnabled", false);
            payload.put("lastWriteAuditTime", null);
            payload.put("lastWriteAuditSource", null);
        }
        return ResponseEntity.ok(ApiResponse.ok(payload));
    }

    private Instant parseBackupTimestamp(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
