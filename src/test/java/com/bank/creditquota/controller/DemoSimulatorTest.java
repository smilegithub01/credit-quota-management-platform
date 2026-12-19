package com.bank.creditquota.controller;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.mapper.IntegrationMessageLogMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoSimulatorTest {

    @Test
    void shouldFailClosedWhenSimulatorDisabled() {
        DemoController controller = new DemoController();
        ReflectionTestUtils.setField(controller, "simulatorEnabled", false);

        BusinessException ex1 = assertThrows(BusinessException.class, controller::simulatorPlaybooks);
        assertEquals(403, ex1.getCode());

        BusinessException ex2 = assertThrows(BusinessException.class,
                () -> controller.simulatorDispatch(Map.of("playbook", "TC-14")));
        assertEquals(403, ex2.getCode());

        BusinessException ex3 = assertThrows(BusinessException.class, controller::simulatorReset);
        assertEquals(403, ex3.getCode());
    }

    @Test
    void shouldReturnPlaybooksDispatchWithSimPrefixAndResetOnlySimLogsWhenEnabled() {
        DemoController controller = new DemoController();
        IntegrationMessageLogMapper logMapper = mock(IntegrationMessageLogMapper.class);
        when(logMapper.deleteByEventIdPrefix("SIM_")).thenReturn(3);

        ReflectionTestUtils.setField(controller, "simulatorEnabled", true);
        ReflectionTestUtils.setField(controller, "integrationMessageLogMapper", logMapper);

        ResponseEntity<Map<String, Object>> playbooksResp = controller.simulatorPlaybooks();
        assertEquals(200, playbooksResp.getStatusCode().value());
        assertEquals(Boolean.TRUE, playbooksResp.getBody().get("enabled"));

        ResponseEntity<Map<String, Object>> dispatchResp = controller.simulatorDispatch(
                Map.of("playbook", "TC-14", "eventId", "RAW_NO_PREFIX"));
        String dispatchedId = (String) dispatchResp.getBody().get("eventId");
        assertTrue(dispatchedId.startsWith("SIM_"), "派发事件 ID 必须强制携带 SIM_ 前缀");

        ResponseEntity<Map<String, Object>> resetResp = controller.simulatorReset();
        assertEquals("RESET_COMPLETED", resetResp.getBody().get("status"));
        assertEquals(3, resetResp.getBody().get("deletedMessageLogs"));
        verify(logMapper, times(1)).deleteByEventIdPrefix("SIM_");
    }
}
