package com.bank.creditquota.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 旧模块下线守卫过滤器。
 * 当 {@code uqms.legacy-modules.enabled=false}（默认值，Fail-Closed）时，
 * 统一拦截 {@code /api/v1/postloan/**} 与 {@code /postloan/**} 请求并返回 HTTP 404，
 * 防止演示与试点环境误触已收口下线的押品/贷后接口。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class LegacyModuleGuardFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LegacyModuleGuardFilter.class);

    public static final String API_POSTLOAN_PREFIX = "/api/v1/postloan";
    public static final String LEGACY_POSTLOAN_PREFIX = "/postloan";

    private static final String DISABLED_MESSAGE =
            "旧模块已收口下线，接口不可用（uqms.legacy-modules.enabled=false）";

    private final boolean legacyModulesEnabled;
    private final String[] allowedOrigins;

    @Autowired
    public LegacyModuleGuardFilter(
            @Value("${uqms.legacy-modules.enabled:false}") boolean legacyModulesEnabled,
            @Value("${app.cors.allowed-origins:https://smilegithub01.github.io,http://localhost:8080,http://localhost:8081}") String[] allowedOrigins) {
        this.legacyModulesEnabled = legacyModulesEnabled;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!legacyModulesEnabled && isLegacyPostLoanPath(resolvePath(request))) {
            log.debug("Legacy module request blocked with 404: {} {}", request.getMethod(), request.getRequestURI());
            writeNotFound(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean isLegacyPostLoanPath(String path) {
        if (path == null) {
            return false;
        }
        return path.equals(API_POSTLOAN_PREFIX)
                || path.startsWith(API_POSTLOAN_PREFIX + "/")
                || path.equals(LEGACY_POSTLOAN_PREFIX)
                || path.startsWith(LEGACY_POSTLOAN_PREFIX + "/");
    }

    private String resolvePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private void writeNotFound(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String origin = request.getHeader("Origin");
        if (origin != null && isAllowedOrigin(origin)) {
            response.setHeader("Access-Control-Allow-Origin", origin);
            response.setHeader("Vary", "Origin");
        }
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":404,\"message\":\"" + DISABLED_MESSAGE + "\",\"data\":null}");
    }

    private boolean isAllowedOrigin(String origin) {
        if (allowedOrigins == null) {
            return false;
        }
        for (String allowed : allowedOrigins) {
            if (origin.equals(allowed.trim())) {
                return true;
            }
        }
        return false;
    }
}
