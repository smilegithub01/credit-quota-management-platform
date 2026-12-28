package com.bank.creditquota.config;

import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.LocalDateTime;
import java.util.Set;

/** WebConfig 注册在 /api/**，兼容 /api/quota、JWT 管理入口及已验签入站请求。 */
@Component
public class OperationLogInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(OperationLogInterceptor.class);
    private static final String START = OperationLogInterceptor.class.getName() + ".start";
    static final String SUMMARY = OperationLogInterceptor.class.getName() + ".summary";
    private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
    private final SysOperationLogMapper mapper;

    public OperationLogInterceptor(SysOperationLogMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!WRITES.contains(request.getMethod()) || !path.startsWith("/api/")
                || path.startsWith("/api/v1/ai/") || path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/auth/logout")) return true;

        String operation = handler instanceof HandlerMethod method
                ? method.getBeanType().getSimpleName() + "." + method.getMethod().getName()
                : request.getMethod();
        var summary = new WriteAuditAdvice.Summary(operation);
        summary.append("query", request.getParameterMap());
        Object event = request.getAttribute(HmacInboundAuthFilter.ATTR_EVENT_ID);
        if (event != null) summary.append("eventId", event);
        request.setAttribute(SUMMARY, summary);
        request.setAttribute(START, System.currentTimeMillis());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        if (!(request.getAttribute(SUMMARY) instanceof WriteAuditAdvice.Summary summary)) return;
        Object source = request.getAttribute(HmacInboundAuthFilter.ATTR_SOURCE_SYSTEM);
        Object user = request.getAttribute("authUsername");
        SysOperationLog entry = new SysOperationLog();
        entry.setOperator(clean(source != null ? source : user != null ? user : "anonymous", 64));
        entry.setSource(source != null ? clean("HMAC/" + source, 128) : user != null ? "JWT" : "UNAUTHENTICATED");
        entry.setMethod(request.getMethod());
        entry.setPath(clean(request.getRequestURI(), 255));
        entry.setIp(clean(request.getRemoteAddr(), 64));
        entry.setChangeSummary(summary.toString());
        entry.setStatusCode(ex != null && response.getStatus() < 400 ? 500 : response.getStatus());
        entry.setDurationMs(System.currentTimeMillis() - (Long) request.getAttribute(START));
        entry.setCreatedTime(LocalDateTime.now());
        // 不依赖数据库插入成功才输出审计记录，且不把原始请求、异常消息或凭据写入日志。
        log.info("AUDIT_WRITE operator={} source={} ip={} method={} path={} change={} status={} durationMs={} time={}",
                entry.getOperator(), entry.getSource(), entry.getIp(), entry.getMethod(), entry.getPath(),
                entry.getChangeSummary(), entry.getStatusCode(), entry.getDurationMs(), entry.getCreatedTime());
        try {
            if (mapper.insert(entry) != 1) log.error("操作审计未落库，详见 AUDIT_WRITE");
        } catch (RuntimeException e) {
            log.error("操作审计落库失败，详见 AUDIT_WRITE ({})", e.getClass().getSimpleName());
        }
    }

    static String clean(Object value, int max) {
        String text = String.valueOf(value).replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "_");
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }
}
