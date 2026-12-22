package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.GlobalExceptionHandler;
import com.bank.creditquota.config.HmacInboundProperties;
import com.bank.creditquota.mapper.IntegrationMessageLogMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoSimulatorTest {

    @Test
    void shouldFailClosedWhenSimulatorDisabled() {
        DemoController controller = new DemoController();
        ReflectionTestUtils.setField(controller, "simulatorEnabled", false);

        ResponseEntity<Map<String, Object>> statusResp = controller.simulatorStatus();
        assertEquals(200, statusResp.getStatusCode().value());
        assertEquals(Boolean.FALSE, statusResp.getBody().get("enabled"));

        BusinessException ex1 = assertThrows(BusinessException.class, controller::simulatorPlaybooks);
        assertEquals(403, ex1.getCode());

        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> controller.simulatorDispatch(Map.of("playbook", "TC-14")));
        assertEquals(403, ex2.getCode());

        BusinessException ex3 = assertThrows(BusinessException.class, controller::simulatorReset);
        assertEquals(403, ex3.getCode());
    }

    @Test
    void shouldReturnStatusPlaybooksDispatchWithoutHmacClientsAndResetOnlySimLogs() {
        DemoController controller = new DemoController();
        IntegrationMessageLogMapper logMapper = mock(IntegrationMessageLogMapper.class);
        when(logMapper.deleteByEventIdPrefix("SIM_")).thenReturn(3);
        HmacInboundProperties emptyHmacProps = new HmacInboundProperties();

        ReflectionTestUtils.setField(controller, "simulatorEnabled", true);
        ReflectionTestUtils.setField(controller, "integrationMessageLogMapper", logMapper);
        ReflectionTestUtils.setField(controller, "hmacInboundProperties", emptyHmacProps);

        ResponseEntity<Map<String, Object>> statusResp = controller.simulatorStatus();
        assertEquals(200, statusResp.getStatusCode().value());
        assertEquals(Boolean.TRUE, statusResp.getBody().get("enabled"));
        assertEquals("SIM_", statusResp.getBody().get("eventPrefix"));
        assertEquals(0, statusResp.getBody().get("configuredInboundClients"));

        ResponseEntity<Map<String, Object>> playbooksResp = controller.simulatorPlaybooks();
        assertEquals(200, playbooksResp.getStatusCode().value());
        assertEquals(Boolean.TRUE, playbooksResp.getBody().get("enabled"));

        ResponseEntity<Map<String, Object>> dispatchResp = controller.simulatorDispatch(
                Map.of("playbook", "TC-14", "eventId", "RAW_NO_PREFIX"));
        String dispatchedId = (String) dispatchResp.getBody().get("eventId");
        assertTrue(dispatchedId.startsWith("SIM_"), "派发事件 ID 必须强制携带 SIM_ 前缀");

        ResponseEntity<Map<String, Object>> scenarioDispatchResp = controller.simulatorDispatch(
                Map.of("scenarioCode", "ACCEPTANCE_MARGIN_CHECK", "sourceSystem", "TRADE_FINANCE", "eventId", "SIM_EVT_001"));
        assertEquals("ACCEPTANCE_MARGIN_CHECK", scenarioDispatchResp.getBody().get("playbook"));
        assertEquals("TRADE_FINANCE", scenarioDispatchResp.getBody().get("sourceSystem"));
        assertEquals("SIM_EVT_001", scenarioDispatchResp.getBody().get("eventId"));

        ResponseEntity<Map<String, Object>> resetResp = controller.simulatorReset();
        assertEquals("RESET_COMPLETED", resetResp.getBody().get("status"));
        assertEquals(3, resetResp.getBody().get("deletedMessageLogs"));
        verify(logMapper, times(1)).deleteByEventIdPrefix("SIM_");
    }

    @Test
    void shouldReturn4xxInsteadOf500ForMissingRouteMethodOrBadJson() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        ResponseEntity<ApiResponse<Void>> notFound = handler.handleNoResource(
                new NoResourceFoundException(HttpMethod.GET, "/api/v1/demo/simulator/status", "api/v1/demo/simulator/status"));
        assertEquals(404, notFound.getStatusCode().value());
        assertEquals(404, notFound.getBody().getCode());

        ResponseEntity<ApiResponse<Void>> methodNotAllowed = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("DELETE"));
        assertEquals(405, methodNotAllowed.getStatusCode().value());
        assertEquals(405, methodNotAllowed.getBody().getCode());

        ResponseEntity<ApiResponse<Void>> badRequest = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("bad json", (org.springframework.http.HttpInputMessage) null));
        assertEquals(400, badRequest.getStatusCode().value());
        assertEquals(400, badRequest.getBody().getCode());
    }
}
