package com.bank.creditquota.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class HmacInboundAuthFilterTest {

    private static final String SOURCE_SYSTEM = "CORE_BANK";
    private static final String SECRET = "test-inbound-secret-key-for-unit-test";
    private static final String EVENT_ID = "evt-20261219-0001";
    private static final String URI = "/api/v1/inbound/quota-events";
    private static final String BODY = "{\"eventType\":\"DISBURSE\",\"amount\":100000.00}";
    private static final long FIXED_EPOCH_SECOND = 1766150000L;

    private HmacInboundProperties properties;
    private HmacInboundAuthFilter filter;

    @BeforeEach
    void setUp() {
        properties = new HmacInboundProperties();
        properties.setEnabled(true);
        properties.setMaxSkewSeconds(300L);
        properties.setClients(Map.of(SOURCE_SYSTEM, SECRET));
        Clock fixedClock = Clock.fixed(Instant.ofEpochSecond(FIXED_EPOCH_SECOND), ZoneOffset.UTC);
        filter = new HmacInboundAuthFilter(properties, fixedClock);
    }

    private MockHttpServletRequest buildSignedRequest(String sourceSystem,
                                                      String timestamp,
                                                      String eventId,
                                                      String body,
                                                      boolean useBase64) throws Exception {
        byte[] rawBody = body.getBytes(StandardCharsets.UTF_8);
        String bodyHash = HmacInboundAuthFilter.sha256Hex(rawBody);
        String canonical = HmacInboundAuthFilter.buildCanonicalString(
                sourceSystem, timestamp, eventId, "POST", URI, bodyHash);
        byte[] sigBytes = HmacInboundAuthFilter.hmacSha256(SECRET, canonical);
        String signature = useBase64
                ? Base64.getEncoder().encodeToString(sigBytes)
                : HexFormat.of().formatHex(sigBytes);

        MockHttpServletRequest request = new MockHttpServletRequest("POST", URI);
        request.setContentType("application/json");
        request.setCharacterEncoding(StandardCharsets.UTF_8.name());
        request.setContent(rawBody);
        request.addHeader(HmacInboundAuthFilter.HEADER_SOURCE_SYSTEM, sourceSystem);
        request.addHeader(HmacInboundAuthFilter.HEADER_TIMESTAMP, timestamp);
        request.addHeader(HmacInboundAuthFilter.HEADER_EVENT_ID, eventId);
        request.addHeader(HmacInboundAuthFilter.HEADER_SIGNATURE, signature);
        return request;
    }

    @Test
    void validHexSignature_passesAndBodyIsReadableTwice() throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, ts, EVENT_ID, BODY, false);
        MockHttpServletResponse response = new MockHttpServletResponse();

        AtomicReference<String> firstRead = new AtomicReference<>();
        AtomicReference<String> secondRead = new AtomicReference<>();
        AtomicReference<Object> attrSource = new AtomicReference<>();
        AtomicReference<Object> attrEventId = new AtomicReference<>();
        AtomicReference<Object> attrTimestamp = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            firstRead.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            secondRead.set(req.getReader().readLine());
            attrSource.set(req.getAttribute(HmacInboundAuthFilter.ATTR_SOURCE_SYSTEM));
            attrEventId.set(req.getAttribute(HmacInboundAuthFilter.ATTR_EVENT_ID));
            attrTimestamp.set(req.getAttribute(HmacInboundAuthFilter.ATTR_TIMESTAMP));
        });

        assertEquals(200, response.getStatus());
        assertEquals(BODY, firstRead.get());
        assertEquals(BODY, secondRead.get());
        assertEquals(SOURCE_SYSTEM, attrSource.get());
        assertEquals(EVENT_ID, attrEventId.get());
        assertEquals(FIXED_EPOCH_SECOND, attrTimestamp.get());
    }

    @Test
    void validBase64Signature_passes() throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND - 60);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, ts, EVENT_ID, BODY, true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            HmacInboundAuthFilter.HEADER_SOURCE_SYSTEM,
            HmacInboundAuthFilter.HEADER_TIMESTAMP,
            HmacInboundAuthFilter.HEADER_EVENT_ID,
            HmacInboundAuthFilter.HEADER_SIGNATURE
    })
    void missingRequiredHeader_returns401(String headerToRemove) throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, ts, EVENT_ID, BODY, false);
        request.removeHeader(headerToRemove);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
        String respBody = response.getContentAsString(StandardCharsets.UTF_8);
        assertTrue(respBody.contains("\"code\":401"));
        assertTrue(respBody.contains(headerToRemove));
    }

    @Test
    void expiredTimestampOver5Minutes_returns401() throws Exception {
        String expiredTs = String.valueOf(FIXED_EPOCH_SECOND - 301L);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, expiredTs, EVENT_ID, BODY, false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
        assertTrue(response.getContentAsString(StandardCharsets.UTF_8).contains("时间戳"));
    }

    @Test
    void futureTimestampOver5Minutes_returns401() throws Exception {
        String futureTs = String.valueOf(FIXED_EPOCH_SECOND + 301L);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, futureTs, EVENT_ID, BODY, false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void tamperedSignature_returns401WithoutLeakingSecretOrExpectedSignature() throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, ts, EVENT_ID, BODY, false);
        String originalSig = request.getHeader(HmacInboundAuthFilter.HEADER_SIGNATURE);
        String tamperedSig = (originalSig.startsWith("0") ? "1" : "0") + originalSig.substring(1);
        request.removeHeader(HmacInboundAuthFilter.HEADER_SIGNATURE);
        request.addHeader(HmacInboundAuthFilter.HEADER_SIGNATURE, tamperedSig);

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
        String respBody = response.getContentAsString(StandardCharsets.UTF_8);
        assertFalse(respBody.contains(originalSig));
        assertFalse(respBody.contains(SECRET));
    }

    @Test
    void tamperedBodyWithOriginalSignature_returns401() throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND);
        MockHttpServletRequest request = buildSignedRequest(SOURCE_SYSTEM, ts, EVENT_ID, BODY, false);
        request.setContent("{\"eventType\":\"DISBURSE\",\"amount\":999999.00}".getBytes(StandardCharsets.UTF_8));

        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void unknownSourceSystem_failClosedReturns401() throws Exception {
        String ts = String.valueOf(FIXED_EPOCH_SECOND);
        MockHttpServletRequest request = buildSignedRequest("UNKNOWN_SYS", ts, EVENT_ID, BODY, false);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
        assertTrue(response.getContentAsString(StandardCharsets.UTF_8).contains("未授权"));
    }

    @Test
    void nonInboundPath_isNotIntercepted() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/quotas");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertNotNull(chain.getRequest());
    }
}
