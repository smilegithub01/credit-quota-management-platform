package com.bank.creditquota.config;

import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.LocalDateTime;

/**
 * 操作日志拦截器：记录 /api/v1 下的写操作（POST/PUT/DELETE）。
 */
@Component
public class OperationLogInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(OperationLogInterceptor.class);
    private static final String START_ATTR = "opLogStart";

    private final SysOperationLogMapper sysOperationLogMapper;

    public OperationLogInterceptor(SysOperationLogMapper sysOperationLogMapper) {
        this.sysOperationLogMapper = sysOperationLogMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_ATTR, System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        String method = request.getMethod();
        String path = request.getRequestURI();
        boolean write = "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method)
                || "DELETE".equalsIgnoreCase(method);
        if (!write || !path.startsWith("/api/v1") || path.startsWith("/api/v1/auth") || path.startsWith("/api/v1/ai/")) {
            return;
        }
        try {
            Object start = request.getAttribute(START_ATTR);
            SysOperationLog entry = new SysOperationLog();
            Object username = request.getAttribute("authUsername");
            entry.setOperator(username != null ? username.toString() : "anonymous");
            entry.setMethod(method);
            entry.setPath(path);
            entry.setIp(request.getRemoteAddr());
            entry.setStatusCode(response.getStatus());
            entry.setDurationMs(start != null ? System.currentTimeMillis() - (Long) start : null);
            entry.setCreatedTime(LocalDateTime.now());
            sysOperationLogMapper.insert(entry);
            String target = extractTargetSummary(path, request.getQueryString());
            log.info("AUDIT_WRITE operator={} method={} path={} target={} status={} durationMs={} time={}",
                    entry.getOperator(), method, path, target,
                    entry.getStatusCode(), entry.getDurationMs(), entry.getCreatedTime());
        } catch (Exception e) {
            log.warn("操作日志写入失败: {}", e.getMessage());
        }
    }

    private String extractTargetSummary(String path, String queryString) {
        if (path == null) {
            return "-";
        }
        String trimmed = path.replaceFirst("^/api/v1/?", "");
        String target = trimmed.isBlank() ? "/" : trimmed;
        if (queryString != null && !queryString.isBlank()) {
            String sanitized = queryString.replaceAll("(?i)(token|password|secret|key)=[^&]*", "$1=***");
            return target + "?" + sanitized;
        }
        return target;
    }
}
