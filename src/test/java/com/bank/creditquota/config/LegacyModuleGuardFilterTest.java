package com.bank.creditquota.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class LegacyModuleGuardFilterTest {

    private static final String[] ALLOWED_ORIGINS = {"http://localhost:8080"};

    @ParameterizedTest
    @ValueSource(strings = {
            "/postloan",
            "/postloan/summary",
            "/postloan/collaterals/1",
            "/api/v1/postloan",
            "/api/v1/postloan/summary",
            "/api/v1/postloan/inspections"
    })
    void whenDisabled_postLoanPathsReturn404JsonAndStopChain(String uri) throws Exception {
        LegacyModuleGuardFilter filter = new LegacyModuleGuardFilter(false, ALLOWED_ORIGINS);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainInvoked.set(true));

        assertFalse(chainInvoked.get(), "disabled legacy path must not enter filter chain");
        assertEquals(404, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(body.contains("\"code\":404"));
        assertTrue(body.contains("旧模块已收口下线"));
    }

    @Test
    void whenDisabled_corsHeaderSetForAllowedOrigin() throws Exception {
        LegacyModuleGuardFilter filter = new LegacyModuleGuardFilter(false, ALLOWED_ORIGINS);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/postloan/collaterals");
        request.addHeader("Origin", "http://localhost:8080");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(404, response.getStatus());
        assertEquals("http://localhost:8080", response.getHeader("Access-Control-Allow-Origin"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/postloan",
            "/postloan/summary",
            "/api/v1/postloan",
            "/api/v1/postloan/summary"
    })
    void whenEnabled_postLoanPathsPassThroughChain(String uri) throws Exception {
        LegacyModuleGuardFilter filter = new LegacyModuleGuardFilter(true, ALLOWED_ORIGINS);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainInvoked.set(true));

        assertTrue(chainInvoked.get(), "enabled legacy path must pass through filter chain");
        assertEquals(200, response.getStatus());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/quotas",
            "/api/v1/preflight/check",
            "/api/v1/inbound/quota-events",
            "/api/v1/auth/login",
            "/actuator/health"
    })
    void whenDisabled_coreEndpointsPassThroughUnaffected(String uri) throws Exception {
        LegacyModuleGuardFilter filter = new LegacyModuleGuardFilter(false, ALLOWED_ORIGINS);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainInvoked = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainInvoked.set(true));

        assertTrue(chainInvoked.get(), "core endpoint must not be blocked by legacy guard");
        assertEquals(200, response.getStatus());
    }
}
