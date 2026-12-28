package com.bank.creditquota.config;

import com.bank.creditquota.common.GlobalExceptionHandler;
import com.bank.creditquota.controller.DemoController;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import jakarta.validation.Valid;
import com.bank.creditquota.entity.SysOperationLog;
import com.bank.creditquota.mapper.SysOperationLogMapper;
import com.bank.creditquota.service.DemoDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OperationLogInterceptorTest {
    private final SysOperationLogMapper mapper = mock(SysOperationLogMapper.class);
    private final DemoDataService data = mock(DemoDataService.class);
    private final DemoController demo = new DemoController();
    private MockMvc mvc;

    @RestController
    static class Writes {
        @PostMapping({"/api/quota/occupy", "/api/v1/inbound/limits/reduce"})
        QuotaResponseDTO occupy(@RequestBody Map<String, Object> command) {
            QuotaResponseDTO response = new QuotaResponseDTO();
            response.setSuccess(false);
            return response;
        }

        @PostMapping("/api/v1/quotas/preflight-check")
        PreflightCheckResponseDTO check(@Valid @RequestBody PreflightCheckRequestDTO request) {
            var result = new PreflightCheckResponseDTO();
            result.setDecision("BLOCK");
            result.setErrorCode("UQMS-B002");
            result.setSnapshotNo("PCK-1");
            return result;
        }

        @PutMapping("/api/v1/auth/password")
        void changePassword(@RequestBody Map<String, String> body) {}

        @PatchMapping("/api/v1/system/users/9")
        void update(@RequestBody Map<String, Object> body) {}

        @DeleteMapping("/api/v1/quotas/7")
        void remove() {}
    }

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(demo, "demoDataService", data);
        when(mapper.insert(any())).thenReturn(1);
        mvc = MockMvcBuilders.standaloneSetup(demo, new Writes())
                .setControllerAdvice(new WriteAuditAdvice(), new GlobalExceptionHandler())
                .addInterceptors(new OperationLogInterceptor(mapper)).build();
    }

    @Test
    void recordsAuthenticatedOriginAndChangeWithoutSecretsOrFreeText() throws Exception {
        mvc.perform(post("/api/quota/occupy").requestAttr("authUsername", "maker")
                        .param("token", "never-query").param("confirm", "true")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"quotaId":3,"amount":100.25,"operator":"never-user","remarks":"never-text",
                             "credentials":{"secret":"never-secret"}}
                            """))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/inbound/limits/reduce")
                        .requestAttr(HmacInboundAuthFilter.ATTR_SOURCE_SYSTEM, "CORE")
                        .requestAttr(HmacInboundAuthFilter.ATTR_EVENT_ID, "EVT-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"payload":{"customerId":"C1","amount":200,"password":"never-body"}}
                            """))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/auth/password").requestAttr("authUsername", "maker")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"oldPassword":"never-old","newPassword":"never-new"}
                            """))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/v1/system/users/9").requestAttr("authUsername", "admin")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                            {"roleIds":[4,5],"status":"ACTIVE"}
                            """))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/quotas/7").requestAttr("authUsername", "admin"))
                .andExpect(status().isOk());

        var captured = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(mapper, times(5)).insert(captured.capture());
        var logs = captured.getAllValues();
        for (var log : logs) {
            assertNotNull(log.getCreatedTime());
            assertNotNull(log.getDurationMs());
            assertNotNull(log.getIp());
            assertEquals(200, log.getStatusCode());
            assertFalse(log.toString().contains("never-"));
        }
        assertEquals("maker", logs.get(0).getOperator());
        assertEquals("JWT", logs.get(0).getSource());
        assertEquals("/api/quota/occupy", logs.get(0).getPath());
        for (String value : new String[]{"quotaId=3", "amount=100.25", "confirm=", "success=false"}) {
            assertTrue(logs.get(0).getChangeSummary().contains(value), value);
        }
        assertEquals("CORE", logs.get(1).getOperator());
        assertEquals("HMAC/CORE", logs.get(1).getSource());
        assertTrue(logs.get(1).getChangeSummary().contains("EVT-2"));
        assertTrue(logs.get(1).getChangeSummary().contains("amount=200"));
        assertTrue(logs.get(2).getChangeSummary().contains("changePassword"));
        assertTrue(logs.get(3).getChangeSummary().contains("roleIds=5"));
        assertEquals("DELETE", logs.get(4).getMethod());
        assertTrue(logs.get(4).getChangeSummary().contains("remove"));
    }

    @Test
    void auditDistinguishesValidationFailureFromBusinessBlock() throws Exception {
        String path = "/api/v1/quotas/preflight-check";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":100,\"actionType\":\"OCCUPY\"}"))
                .andExpect(status().isOk());
        var captured = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(mapper, times(2)).insert(captured.capture());
        assertEquals(400, captured.getAllValues().get(0).getStatusCode());
        assertEquals(200, captured.getValue().getStatusCode());
        for (String key : new String[]{"BLOCK", "UQMS-B002", "PCK-1"}) {
            assertTrue(captured.getValue().getChangeSummary().contains(key));
        }
    }

    @Test
    void demoWritesRequireBothSwitchAndConfirmationAndLogRejections() throws Exception {
        assertEquals(false, demo.status().getBody().get("demoWriteEnabled"));
        mvc.perform(get("/api/v1/demo/status")).andExpect(status().isOk());
        verifyNoInteractions(mapper);
        for (String route : new String[]{"generate", "reset"}) {
            mvc.perform(post("/api/v1/demo/" + route).param("confirm", "true"))
                    .andExpect(status().isForbidden());
        }
        ReflectionTestUtils.setField(demo, "demoWriteEnabled", true);
        for (String route : new String[]{"generate", "reset"}) {
            mvc.perform(post("/api/v1/demo/" + route)).andExpect(status().isBadRequest());
        }
        verify(data, never()).generate(any());
        verify(data, never()).reset();
        when(data.generate(any())).thenReturn(Map.of("success", true, "occupiedEvents", 2, "message", "never-result"));
        mvc.perform(post("/api/v1/demo/generate").param("confirm", "true")
                        .requestAttr("authUsername", "maker").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"eventCount":2,"actions":["OCCUPY"],"quotaIds":[3]}
                            """))
                .andExpect(status().isOk());
        verify(data).generate(any());
        var captured = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(mapper, times(5)).insert(captured.capture());
        assertEquals(java.util.List.of(403, 403, 400, 400, 200),
                captured.getAllValues().stream().map(SysOperationLog::getStatusCode).toList());
        assertTrue(captured.getValue().getChangeSummary().contains("eventCount=2"));
        assertTrue(captured.getValue().getChangeSummary().contains("OCCUPY"));
        assertTrue(captured.getValue().getChangeSummary().contains("occupiedEvents=2"));
        assertFalse(captured.getValue().getChangeSummary().contains("never-result"));
    }
}
