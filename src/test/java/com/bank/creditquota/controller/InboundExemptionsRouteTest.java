package com.bank.creditquota.controller;

import com.bank.creditquota.common.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InboundExemptionsRouteTest {
    @Test
    void oldSyncPathHasNoHandlerButAdjacentInboundRouteIsStillRegistered() throws Exception {
        var controller = new InboundIntegrationController(null, null, null, null, null, null);
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        var removed = mvc.perform(post("/api/v1/inbound/exemptions/sync").contentType("application/json").content("{}"))
                .andExpect(status().isNotFound()).andReturn();
        assertNull(removed.getHandler());
        // 空请求体在参数绑定阶段返回 400，确认控制器已加载且不会进入写业务。
        mvc.perform(post("/api/v1/inbound/approvals/sync").contentType("application/json"))
                .andExpect(status().isBadRequest());
    }
}
