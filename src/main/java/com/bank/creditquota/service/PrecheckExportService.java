package com.bank.creditquota.service;

import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO.RuleCheckItem;
import com.bank.creditquota.dto.RescuePlanOption;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.bank.creditquota.mapper.PrecheckSnapshotMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预检核对单导出服务。
 * 支持将 t_precheck_snapshot 导出为打印版 HTML、CSV、JSON 三种格式（不做服务端 PDF）。
 * 安全保障：
 * - HTML 输出严格转义防 XSS
 * - CSV 输出防公式注入（=、+、-、@、\t、\r 前置单引号）并按 RFC-4180 转义
 */
@Service
public class PrecheckExportService {

    private final PrecheckSnapshotMapper snapshotMapper;
    private final ObjectMapper objectMapper;

    @Autowired
    public PrecheckExportService(@Autowired(required = false) PrecheckSnapshotMapper snapshotMapper,
                                 @Autowired(required = false) ObjectMapper objectMapper) {
        this.snapshotMapper = snapshotMapper;
        this.objectMapper = objectMapper != null ? objectMapper : defaultObjectMapper();
    }

    public PrecheckSnapshot getSnapshotOrNull(String snapshotNo) {
        if (snapshotMapper == null || snapshotNo == null || snapshotNo.isBlank()) {
            return null;
        }
        return snapshotMapper.selectBySnapshotNo(snapshotNo.trim());
    }

    /**
     * 导出打印版 HTML 核对单（内置 @media print 样式，全字段严格 HTML 转义）。
     */
    public String exportHtml(PrecheckSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("预检快照不存在");
        }
        PreflightCheckResponseDTO parsedResult = parseResultJson(snapshot.getResultJson());

        StringBuilder sb = new StringBuilder(2048);
        sb.append("<!DOCTYPE html>\n<html lang=\"zh-CN\">\n<head>\n")
                .append("<meta charset=\"UTF-8\">\n")
                .append("<title>授信额度预检核对单 - ").append(escapeHtml(snapshot.getSnapshotNo())).append("</title>\n")
                .append("<style>\n")
                .append("body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',sans-serif;color:#1f2937;margin:24px;line-height:1.5;}\n")
                .append("h1{font-size:20px;margin:0 0 8px 0;color:#111827;}\n")
                .append("h2{font-size:15px;margin:20px 0 8px 0;border-bottom:1px solid #d1d5db;padding-bottom:4px;}\n")
                .append("table{width:100%;border-collapse:collapse;margin-bottom:12px;font-size:13px;}\n")
                .append("th,td{border:1px solid #d1d5db;padding:6px 8px;text-align:left;vertical-align:top;}\n")
                .append("th{background:#f3f4f6;font-weight:600;}\n")
                .append(".badge{display:inline-block;padding:2px 8px;border-radius:4px;font-weight:600;font-size:12px;}\n")
                .append(".PASS{background:#dcfce7;color:#166534;}\n")
                .append(".CONDITIONAL_PASS{background:#fef9c3;color:#854d0e;}\n")
                .append(".WARN{background:#fef3c7;color:#92400e;}\n")
                .append(".BLOCK,.REJECT{background:#fee2e2;color:#991b1b;}\n")
                .append("@media print{body{margin:10px;} .no-print{display:none;}}\n")
                .append("</style>\n</head>\n<body>\n");

        String decision = safeStr(snapshot.getCheckDecision());
        sb.append("<h1>授信额度预检核对单</h1>\n")
                .append("<p>快照编号：<strong>").append(escapeHtml(snapshot.getSnapshotNo()))
                .append("</strong> &nbsp;|&nbsp; 预检结论：<span class=\"badge ").append(escapeHtml(decisionClass(decision)))
                .append("\">").append(escapeHtml(decision)).append("</span></p>\n");

        // 基础信息与四元口径表
        sb.append("<h2>一、快照基础信息与敞口折算</h2>\n<table>\n")
                .append("<tr><th>客户ID</th><td>").append(escapeHtml(snapshot.getCustomerId()))
                .append("</td><th>额度节点ID</th><td>").append(escapeHtml(snapshot.getQuotaId()))
                .append("</td></tr>\n")
                .append("<tr><th>业务产品</th><td>").append(escapeHtml(snapshot.getProductCode()))
                .append("</td><th>试算人</th><td>").append(escapeHtml(snapshot.getCreatedBy()))
                .append("</td></tr>\n")
                .append("<tr><th>原币币种/金额</th><td>").append(escapeHtml(snapshot.getOrigCurrency()))
                .append(" ").append(escapeHtml(fmt(snapshot.getOrigAmt())))
                .append("</td><th>折算汇率</th><td>").append(escapeHtml(snapshot.getFxRate()))
                .append("</td></tr>\n")
                .append("<tr><th>折人民币名义金额</th><td>").append(escapeHtml(fmt(snapshot.getCnyNominalAmt())))
                .append(" 元</td><th>折人民币敞口金额</th><td>").append(escapeHtml(fmt(snapshot.getCnyExposureAmt())))
                .append(" 元</td></tr>\n")
                .append("<tr><th>创建时间</th><td>").append(escapeHtml(snapshot.getCreatedTime()))
                .append("</td><th>过期时间</th><td>").append(escapeHtml(snapshot.getExpiresAt()))
                .append("</td></tr>\n");
        if (parsedResult != null) {
            sb.append("<tr><th>敞口统计口径</th><td>").append(escapeHtml(parsedResult.getExposureBasisMode()))
                    .append("</td><th>主错误码</th><td>").append(escapeHtml(parsedResult.getErrorCode()))
                    .append("</td></tr>\n")
                    .append("<tr><th>总结说明</th><td colspan=\"3\">").append(escapeHtml(parsedResult.getSummary()))
                    .append("</td></tr>\n");
        }
        sb.append("</table>\n");

        // 规则明细表
        if (parsedResult != null && parsedResult.getRules() != null && !parsedResult.getRules().isEmpty()) {
            sb.append("<h2>二、逐条规则校验明细</h2>\n<table>\n")
                    .append("<tr><th>规则编码</th><th>规则名称</th><th>当前值</th><th>阈值/来源</th><th>试算结果</th><th>状态</th><th>说明</th></tr>\n");
            for (RuleCheckItem r : parsedResult.getRules()) {
                sb.append("<tr>")
                        .append("<td>").append(escapeHtml(r.getRuleCode())).append("</td>")
                        .append("<td>").append(escapeHtml(r.getRuleName())).append("</td>")
                        .append("<td>").append(escapeHtml(r.getCurrentValue())).append("</td>")
                        .append("<td>").append(escapeHtml(r.getThresholdAndSource())).append("</td>")
                        .append("<td>").append(escapeHtml(r.getProjectedValue())).append("</td>")
                        .append("<td><span class=\"badge ").append(escapeHtml(decisionClass(r.getStatus()))).append("\">")
                        .append(escapeHtml(r.getStatus())).append("</span></td>")
                        .append("<td>").append(escapeHtml(r.getMessage())).append("</td>")
                        .append("</tr>\n");
            }
            sb.append("</table>\n");
        }

        // 破局方案表
        if (parsedResult != null && parsedResult.getRescuePlans() != null && !parsedResult.getRescuePlans().isEmpty()) {
            sb.append("<h2>三、确定性破局方案</h2>\n<table>\n")
                    .append("<tr><th>方案类型</th><th>错误码</th><th>方案标题</th><th>需补足/调整金额(元)</th><th>计算口径</th></tr>\n");
            for (RescuePlanOption p : parsedResult.getRescuePlans()) {
                sb.append("<tr>")
                        .append("<td>").append(escapeHtml(p.getPlanType())).append("</td>")
                        .append("<td>").append(escapeHtml(p.getErrorCode())).append("</td>")
                        .append("<td>").append(escapeHtml(p.getTitle())).append("</td>")
                        .append("<td>").append(escapeHtml(fmt(p.getRequiredAmount()))).append("</td>")
                        .append("<td>").append(escapeHtml(p.getFormula())).append("</td>")
                        .append("</tr>\n");
            }
            sb.append("</table>\n");
        }

        sb.append("<p style=\"font-size:11px;color:#6b7280;margin-top:20px;\">本核对单由 UQMS 预检引擎生成，仅供业务前风控核对，不产生实际额度占用副作用。</p>\n")
                .append("</body>\n</html>\n");
        return sb.toString();
    }

    /**
     * 导出 CSV 核对单（UTF-8 BOM + 防公式注入 + RFC-4180 转义）。
     */
    public String exportCsv(PrecheckSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("预检快照不存在");
        }
        PreflightCheckResponseDTO parsedResult = parseResultJson(snapshot.getResultJson());
        StringBuilder sb = new StringBuilder(1024);
        // UTF-8 BOM，便于 Excel 正确识别中文
        sb.append('\uFEFF');
        sb.append("section,code,name,current_value,threshold_or_formula,projected_or_amount,status,message\n");

        appendCsvRow(sb, "SNAPSHOT",
                snapshot.getSnapshotNo(),
                snapshot.getCustomerId(),
                fmt(snapshot.getOrigAmt()) + " " + safeStr(snapshot.getOrigCurrency()),
                "FX=" + safeStr(snapshot.getFxRate()),
                fmt(snapshot.getCnyExposureAmt()),
                snapshot.getCheckDecision(),
                parsedResult != null ? parsedResult.getSummary() : "");

        if (parsedResult != null && parsedResult.getRules() != null) {
            for (RuleCheckItem r : parsedResult.getRules()) {
                appendCsvRow(sb, "RULE",
                        r.getRuleCode(),
                        r.getRuleName(),
                        r.getCurrentValue(),
                        r.getThresholdAndSource(),
                        r.getProjectedValue(),
                        r.getStatus(),
                        r.getMessage());
            }
        }

        if (parsedResult != null && parsedResult.getRescuePlans() != null) {
            for (RescuePlanOption p : parsedResult.getRescuePlans()) {
                appendCsvRow(sb, "RESCUE_PLAN",
                        p.getErrorCode(),
                        p.getPlanType(),
                        p.getTitle(),
                        p.getFormula(),
                        fmt(p.getRequiredAmount()),
                        p.isRecommended() ? "RECOMMENDED" : "ALTERNATIVE",
                        p.getDescription());
            }
        }

        return sb.toString();
    }

    /**
     * 导出 JSON 核对单（安全序列化，不重复转义）。
     */
    public String exportJson(PrecheckSnapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("预检快照不存在");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("snapshotNo", snapshot.getSnapshotNo());
        payload.put("customerId", snapshot.getCustomerId());
        payload.put("quotaId", snapshot.getQuotaId());
        payload.put("productCode", snapshot.getProductCode());
        payload.put("origCurrency", snapshot.getOrigCurrency());
        payload.put("origAmt", snapshot.getOrigAmt());
        payload.put("fxRate", snapshot.getFxRate());
        payload.put("cnyNominalAmt", snapshot.getCnyNominalAmt());
        payload.put("cnyExposureAmt", snapshot.getCnyExposureAmt());
        payload.put("checkDecision", snapshot.getCheckDecision());
        payload.put("expiresAt", snapshot.getExpiresAt());
        payload.put("createdBy", snapshot.getCreatedBy());
        payload.put("createdTime", snapshot.getCreatedTime());
        payload.put("request", parseRawJson(snapshot.getRequestJson()));
        payload.put("result", parseRawJson(snapshot.getResultJson()));

        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化预检快照 JSON 失败", e);
        }
    }

    /**
     * 严格 HTML 转义（防 XSS）。
     */
    public static String escapeHtml(Object value) {
        if (value == null) {
            return "";
        }
        String raw = String.valueOf(value);
        StringBuilder out = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#x27;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * CSV 单元格安全转义：防公式注入 + RFC-4180 双引号包裹。
     */
    public static String escapeCsvCell(Object value) {
        String raw = value == null ? "" : String.valueOf(value);
        if (!raw.isEmpty() && isFormulaTrigger(raw)) {
            raw = "'" + raw;
        }
        String escaped = raw.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }

    private static boolean isFormulaTrigger(String raw) {
        char first = raw.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return true;
        }
        String trimmed = raw.stripLeading();
        if (!trimmed.isEmpty()) {
            char tFirst = trimmed.charAt(0);
            return tFirst == '=' || tFirst == '+' || tFirst == '-' || tFirst == '@';
        }
        return false;
    }

    private void appendCsvRow(StringBuilder sb, Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escapeCsvCell(cells[i]));
        }
        sb.append('\n');
    }

    private PreflightCheckResponseDTO parseResultJson(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(resultJson, PreflightCheckResponseDTO.class);
        } catch (Exception e) {
            return null;
        }
    }

    private Object parseRawJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, Object.class);
        } catch (Exception e) {
            return json;
        }
    }

    private String decisionClass(String decision) {
        if (decision == null) {
            return "";
        }
        return switch (decision) {
            case "PASS", "CONDITIONAL_PASS", "WARN", "BLOCK", "REJECT" -> decision;
            default -> "";
        };
    }

    private String fmt(BigDecimal v) {
        if (v == null) {
            return "0.00";
        }
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private String safeStr(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static ObjectMapper defaultObjectMapper() {
        ObjectMapper om = new ObjectMapper();
        om.registerModule(new JavaTimeModule());
        return om;
    }
}
