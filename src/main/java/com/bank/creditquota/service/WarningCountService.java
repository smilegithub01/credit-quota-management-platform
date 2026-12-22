package com.bank.creditquota.service;

import com.bank.creditquota.entity.CreditOccupancy;
import com.bank.creditquota.entity.RiskWarning;
import com.bank.creditquota.mapper.CreditOccupancyMapper;
import com.bank.creditquota.mapper.RiskWarningMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预警计数与预占超时聚合单源服务（Batch 2 轨道 A）。
 * <p>
 * 唯一权威口径：「存量预警」 = {@code t_risk_warning.warning_status IN ('UNHANDLED', 'HANDLING')}。
 * 工作台卡片、待办区、预警页列表、AI facts 均消费本服务，确保四处同源同数。
 */
@Service
public class WarningCountService {

    public static final String STATUS_UNHANDLED = "UNHANDLED";
    public static final String STATUS_HANDLING = "HANDLING";
    public static final String STATUS_HANDLED = "HANDLED";
    public static final String STATUS_IGNORED = "IGNORED";
    public static final String STATUS_OTHER = "OTHER";

    public static final int DEFAULT_HOLD_TIMEOUT_MIN = 30;
    public static final String ACTIVE_CALIBER_NOTE = "存量预警 = warning_status IN ('UNHANDLED', 'HANDLING')";

    private final RiskWarningMapper riskWarningMapper;
    private final CreditOccupancyMapper creditOccupancyMapper;
    private final ControlRulePolicyService policyService;

    @Autowired
    public WarningCountService(RiskWarningMapper riskWarningMapper,
                               @Autowired(required = false) CreditOccupancyMapper creditOccupancyMapper,
                               @Autowired(required = false) ControlRulePolicyService policyService) {
        this.riskWarningMapper = riskWarningMapper;
        this.creditOccupancyMapper = creditOccupancyMapper;
        this.policyService = policyService;
    }

    public WarningCountService(RiskWarningMapper riskWarningMapper) {
        this(riskWarningMapper, null, null);
    }

    public static boolean isActiveWarning(RiskWarning w) {
        if (w == null || w.getWarningStatus() == null) {
            return false;
        }
        String st = w.getWarningStatus().trim().toUpperCase();
        return STATUS_UNHANDLED.equals(st) || STATUS_HANDLING.equals(st);
    }

    public List<RiskWarning> listAllWarnings(String customerId) {
        List<RiskWarning> rows = (customerId != null && !customerId.isBlank())
                ? riskWarningMapper.selectByCustomerId(customerId.trim())
                : riskWarningMapper.selectAll();
        return rows != null ? rows : Collections.emptyList();
    }

    public List<RiskWarning> listActiveWarnings(String customerId) {
        List<RiskWarning> active = new ArrayList<>();
        for (RiskWarning w : listAllWarnings(customerId)) {
            if (isActiveWarning(w)) {
                active.add(w);
            }
        }
        return active;
    }

    public long getActiveWarningCount(String customerId) {
        return listActiveWarnings(customerId).size();
    }

    /**
     * 预占超时预警聚合（无超时记录时诚实返回空列表与 0）。
     */
    public List<Map<String, Object>> getHoldTimeoutAlerts(String customerId) {
        if (creditOccupancyMapper == null) {
            return Collections.emptyList();
        }
        int timeoutMin = policyService != null
                ? policyService.resolveThreshold("PRE_OCCUPY_TIMEOUT_MIN", BigDecimal.valueOf(DEFAULT_HOLD_TIMEOUT_MIN)).intValue()
                : DEFAULT_HOLD_TIMEOUT_MIN;
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(Math.max(1, timeoutMin));
        List<CreditOccupancy> expired = creditOccupancyMapper.selectExpiredPreOccupies(deadline);
        if (expired == null || expired.isEmpty()) {
            return Collections.emptyList();
        }
        String cidFilter = (customerId != null && !customerId.isBlank()) ? customerId.trim() : null;
        List<Map<String, Object>> items = new ArrayList<>();
        for (CreditOccupancy occ : expired) {
            if (occ == null) {
                continue;
            }
            if (cidFilter != null && !cidFilter.equals(occ.getCustomerId())) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("category", "PRE_OCCUPY_TIMEOUT");
            item.put("level", "CRITICAL");
            item.put("quotaId", occ.getQuotaId());
            item.put("customerId", occ.getCustomerId());
            item.put("businessRefNo", occ.getBusinessRefNo());
            item.put("metricValue", occ.getCnyNominalAmt() != null ? occ.getCnyNominalAmt() : BigDecimal.ZERO);
            item.put("metricUnit", "AMOUNT");
            item.put("timeoutMinutes", timeoutMin);
            item.put("description", "预占超时未确认回执（超 " + timeoutMin + " 分钟）");
            items.add(item);
        }
        return items;
    }

    /**
     * 结构化可对账汇总：statusCounts 互斥且 SUM(statusCounts) == total。
     */
    public Map<String, Object> summary(String customerId) {
        List<RiskWarning> all = listAllWarnings(customerId);
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        statusCounts.put(STATUS_UNHANDLED, 0L);
        statusCounts.put(STATUS_HANDLING, 0L);
        statusCounts.put(STATUS_HANDLED, 0L);
        statusCounts.put(STATUS_IGNORED, 0L);
        statusCounts.put(STATUS_OTHER, 0L);

        List<RiskWarning> activeWarnings = new ArrayList<>();
        for (RiskWarning w : all) {
            String raw = (w != null && w.getWarningStatus() != null)
                    ? w.getWarningStatus().trim().toUpperCase() : STATUS_OTHER;
            switch (raw) {
                case STATUS_UNHANDLED -> {
                    statusCounts.put(STATUS_UNHANDLED, statusCounts.get(STATUS_UNHANDLED) + 1L);
                    activeWarnings.add(w);
                }
                case STATUS_HANDLING -> {
                    statusCounts.put(STATUS_HANDLING, statusCounts.get(STATUS_HANDLING) + 1L);
                    activeWarnings.add(w);
                }
                case STATUS_HANDLED -> statusCounts.put(STATUS_HANDLED, statusCounts.get(STATUS_HANDLED) + 1L);
                case STATUS_IGNORED -> statusCounts.put(STATUS_IGNORED, statusCounts.get(STATUS_IGNORED) + 1L);
                default -> statusCounts.put(STATUS_OTHER, statusCounts.get(STATUS_OTHER) + 1L);
            }
        }

        List<Map<String, Object>> holdTimeoutAlerts = getHoldTimeoutAlerts(customerId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("caliberNote", ACTIVE_CALIBER_NOTE);
        out.put("holdTimeoutCaliber", "PRE_OCCUPY 超过阈值分钟数未确认回执；无超时记录返回空列表与 0");
        out.put("total", (long) all.size());
        out.put("activeCount", (long) activeWarnings.size());
        out.put("statusCounts", statusCounts);
        out.put("activeWarnings", activeWarnings);
        out.put("holdTimeoutCount", holdTimeoutAlerts.size());
        out.put("holdTimeoutAlerts", holdTimeoutAlerts);
        return out;
    }
}
