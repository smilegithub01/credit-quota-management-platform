package com.bank.creditquota.config;

import com.bank.creditquota.common.JwtUtil;
import com.bank.creditquota.service.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * JWT 认证过滤器。
 * app.auth.enabled=false 可临时关闭（前端接线完成前的过渡开关）。
 * 白名单：登录接口、健康检查、OPTIONS 预检、非 /api 路径、以及由 HmacInboundAuthFilter 独立管控的 /api/v1/inbound/**。
 * 权限：/system/** 仅 ADMIN；写操作（POST/PUT/DELETE）不允许 VIEWER。
 */
@Component
public class AuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AuthFilter.class);

    private final AuthService authService;

    @Value("${app.auth.enabled:true}")
    private boolean enabled;

    @Value("${app.cors.allowed-origins:https://smilegithub01.github.io,http://localhost:8080,http://localhost:8081}")
    private String[] allowedOrigins;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!enabled
                || "OPTIONS".equalsIgnoreCase(request.getMethod())
                || !path.startsWith("/api/")
                || path.equals("/api/v1/auth/login")
                || path.equals("/api/v1/inbound")
                || path.startsWith("/api/v1/inbound/")
                || path.startsWith("/actuator")) {
            chain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            reject(request, response, 401, "未登录或令牌缺失");
            return;
        }
        Map<String, Object> claims;
        try {
            claims = JwtUtil.parse(header.substring(7), authService.getSecret());
        } catch (Exception e) {
            reject(request, response, 401, e.getMessage());
            return;
        }
        String username = String.valueOf(claims.get("sub"));
        @SuppressWarnings("unchecked")
        List<String> roles = claims.get("roles") instanceof List ? (List<String>) claims.get("roles") : List.of();
        request.setAttribute("authUsername", username);
        request.setAttribute("authRoles", roles);

        if (path.startsWith("/api/v1/system") && !roles.contains("ADMIN")) {
            reject(request, response, 403, "需要管理员权限");
            return;
        }
        boolean writeMethod = "POST".equalsIgnoreCase(request.getMethod())
                || "PUT".equalsIgnoreCase(request.getMethod())
                || "DELETE".equalsIgnoreCase(request.getMethod());
        if (writeMethod && !path.startsWith("/api/v1/auth") && !path.startsWith("/api/v1/ai/") && roles.contains("VIEWER") && roles.size() == 1) {
            reject(request, response, 403, "只读角色无权执行写操作");
            return;
        }
        chain.doFilter(request, response);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, int status, String message) throws IOException {
        // 过滤器层直接写响应会绕过 Spring MVC 的 CORS 处理，
        // 必须手动补 CORS 头，否则浏览器会把 401/403 判定为跨域失败而非业务错误。
        String origin = request.getHeader("Origin");
        if (origin != null && isAllowedOrigin(origin)) {
            response.setHeader("Access-Control-Allow-Origin", origin);
            response.setHeader("Vary", "Origin");
        }
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":" + status + ",\"message\":\"" + message + "\",\"data\":null}");
    }

    private boolean isAllowedOrigin(String origin) {
        if (allowedOrigins == null) return false;
        for (String allowed : allowedOrigins) {
            if (origin.equals(allowed.trim())) return true;
        }
        return false;
    }
}
