package com.bank.creditquota.service;

import com.bank.creditquota.entity.IntegrationMessageLog;
import com.bank.creditquota.mapper.IntegrationMessageLogMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class InboundEnvelopeServiceTest {

    @Test
    void shouldReplayCachedResponseOnDuplicateEventId_TC14() {
        IntegrationMessageLogMapper mapper = mock(IntegrationMessageLogMapper.class);
        InboundEnvelopeService service = new InboundEnvelopeService(mapper, new ObjectMapper());

        IntegrationMessageLog existing = new IntegrationMessageLog();
        existing.setSourceSystem("CORE_BANK");
        existing.setEventId("EVT-TC14-001");
        existing.setProcessStatus(InboundEnvelopeService.STATUS_PROCESSED);
        existing.setResponseJson("{\"status\":\"PROCESSED\",\"quotaId\":1001,\"migratedAmount\":500000}");

        when(mapper.selectBySourceAndEventId("CORE_BANK", "EVT-TC14-001")).thenReturn(existing);

        AtomicInteger handlerCalls = new AtomicInteger(0);
        Map<String, Object> resp = service.execute(
                "CORE_BANK",
                "EVT-TC14-001",
                "LIMIT_REDUCE",
                "REF-001",
                2L,
                Map.of("quotaId", 1001),
                () -> {
                    handlerCalls.incrementAndGet();
                    return Map.of("quotaId", 1001);
                }
        );

        assertEquals(0, handlerCalls.get(), "重复 eventId 禁止再次执行业务处理器");
        assertEquals(Boolean.TRUE, resp.get("idempotentReplay"));
        assertEquals("PROCESSED", resp.get("status"));
        assertEquals(1001, ((Number) resp.get("quotaId")).intValue());
        verify(mapper, never()).insert(any());
        verify(mapper, never()).updateProcessResult(any());
    }

    @Test
    void shouldIgnoreOutOfOrderStaleVersion_TC15() {
        IntegrationMessageLogMapper mapper = mock(IntegrationMessageLogMapper.class);
        InboundEnvelopeService service = new InboundEnvelopeService(mapper, new ObjectMapper());

        when(mapper.selectBySourceAndEventId("CORE_BANK", "EVT-TC15-OLD")).thenReturn(null);
        when(mapper.selectMaxProcessedVersion("CORE_BANK", "APPROVAL_SYNC", "APPR-2026-01")).thenReturn(5L);

        AtomicInteger handlerCalls = new AtomicInteger(0);
        Map<String, Object> resp = service.execute(
                "CORE_BANK",
                "EVT-TC15-OLD",
                "APPROVAL_SYNC",
                "APPR-2026-01",
                3L,
                Map.of("approvalNo", "APPR-2026-01"),
                () -> {
                    handlerCalls.incrementAndGet();
                    return Map.of("status", "PROCESSED");
                }
        );

        assertEquals(0, handlerCalls.get(), "乱序旧版本事件禁止执行业务处理器");
        assertEquals(InboundEnvelopeService.STATUS_OUT_OF_ORDER_IGNORED, resp.get("status"));
        assertEquals(Boolean.FALSE, resp.get("idempotentReplay"));
        assertEquals(3L, resp.get("syncVersion"));
        assertEquals(5L, resp.get("currentMaxVersion"));
        verify(mapper).insert(argThat(log ->
                InboundEnvelopeService.STATUS_IGNORED_STALE.equals(log.getProcessStatus())
                        && "EVT-TC15-OLD".equals(log.getEventId())
                        && Long.valueOf(3L).equals(log.getSyncVersion())));
    }

    @Test
    void shouldProcessFreshEventAndPersistResult() {
        IntegrationMessageLogMapper mapper = mock(IntegrationMessageLogMapper.class);
        InboundEnvelopeService service = new InboundEnvelopeService(mapper, new ObjectMapper());

        when(mapper.selectBySourceAndEventId("LOAN_ORIG", "EVT-NEW-001")).thenReturn(null);
        when(mapper.selectMaxProcessedVersion("LOAN_ORIG", "APPROVAL_SYNC", "APPR-NEW")).thenReturn(1L);

        Map<String, Object> resp = service.execute(
                "LOAN_ORIG",
                "EVT-NEW-001",
                "APPROVAL_SYNC",
                "APPR-NEW",
                2L,
                Map.of("approvalNo", "APPR-NEW"),
                () -> Map.of("approvalNo", "APPR-NEW")
        );

        assertEquals("PROCESSED", resp.get("status"));
        assertEquals(Boolean.FALSE, resp.get("idempotentReplay"));
        assertEquals("APPR-NEW", resp.get("approvalNo"));
        verify(mapper).insert(any(IntegrationMessageLog.class));
        verify(mapper).updateProcessResult(argThat(log ->
                InboundEnvelopeService.STATUS_PROCESSED.equals(log.getProcessStatus())));
    }
}
