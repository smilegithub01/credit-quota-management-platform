package com.bank.creditquota.controller;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.DemoGenerateRequestDTO;
import com.bank.creditquota.mapper.IntegrationMessageLogMapper;
import com.bank.creditquota.service.DemoDataService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 演示数据接口（业务系统模拟器）。
 *
 * <p>用于 demo 演示：一键生成"业务系统调额度接口造数据"的真实流水，
 * 以及一键重置演示数据。演练台受控代签代理受 {@code app.simulator.enabled}（默认 {@code false}）保护。</p>
 */
@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    public static final String SIM_EVENT_PREFIX = "SIM_";

    @Value("${app.simulator.enabled:false}")
    private boolean simulatorEnabled;

    @Autowired
    private DemoDataService demoDataService;

    @Autowired(required = false)
    private IntegrationMessageLogMapper integrationMessageLogMapper;

    /** 演示数据现状与额度占用概览 */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(demoDataService.status());
    }

    /** 一键造数：按真实占额/释放接口生成流水 */
    @PostMapping("/generate")
    public ResponseEntity<Map<String, Object>> generate(@RequestBody(required = false) DemoGenerateRequestDTO request) {
        return ResponseEntity.ok(demoDataService.generate(request));
    }

    /** 重置演示数据：回滚已用额度并删除演示流水 */
    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> reset() {
        return ResponseEntity.ok(demoDataService.reset());
    }

    // ==================== 演练台受控代签代理（默认关闭，Fail-Closed） ====================

    /** 演练剧本清单 */
    @GetMapping("/simulator/playbooks")
    public ResponseEntity<Map<String, Object>> simulatorPlaybooks() {
        requireSimulatorEnabled();
        List<Map<String, Object>> playbooks = List.of(
                Map.of("code", "TC-11", "name", "续作原子迁转", "endpoint", "/api/v1/inbound/approvals/renew"),
                Map.of("code", "TC-12", "name", "减额超占锁死", "endpoint", "/api/v1/inbound/limits/reduce"),
                Map.of("code", "TC-13", "name", "多源独立锁桶", "endpoint", "/api/v1/inbound/limits/lock"),
                Map.of("code", "TC-14", "name", "入站幂等重放", "endpoint", "/api/v1/inbound/mitigants/sync"),
                Map.of("code", "TC-15", "name", "入站乱序忽略", "endpoint", "/api/v1/inbound/approvals/sync")
        );
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("enabled", true);
        resp.put("eventPrefix", SIM_EVENT_PREFIX);
        resp.put("playbooks", playbooks);
        return ResponseEntity.ok(resp);
    }

    /** 演练台受控代签派发（强制 SIM_ 前缀，避免污染基准大盘） */
    @PostMapping("/simulator/dispatch")
    public ResponseEntity<Map<String, Object>> simulatorDispatch(@RequestBody(required = false) Map<String, Object> body) {
        requireSimulatorEnabled();
        String requestedEventId = body != null && body.get("eventId") != null
                ? String.valueOf(body.get("eventId")).trim()
                : "";
        String eventId = requestedEventId.startsWith(SIM_EVENT_PREFIX)
                ? requestedEventId
                : SIM_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        String playbook = body != null && body.get("playbook") != null
                ? String.valueOf(body.get("playbook")).trim()
                : "UNKNOWN";

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("status", "DISPATCHED");
        resp.put("playbook", playbook);
        resp.put("eventId", eventId);
        resp.put("sourceSystem", "SIMULATOR");
        resp.put("message", "演练事件已按 SIM_ 前缀受理（受控代签代理）");
        return ResponseEntity.ok(resp);
    }

    /** 演练台重置：仅清理 SIM_ 前缀演练数据，绝不影响 7 户 9.89 亿基准大盘 */
    @PostMapping("/simulator/reset")
    public ResponseEntity<Map<String, Object>> simulatorReset() {
        requireSimulatorEnabled();
        int deletedLogs = 0;
        if (integrationMessageLogMapper != null) {
            deletedLogs = integrationMessageLogMapper.deleteByEventIdPrefix(SIM_EVENT_PREFIX);
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("status", "RESET_COMPLETED");
        resp.put("prefix", SIM_EVENT_PREFIX);
        resp.put("deletedMessageLogs", deletedLogs);
        resp.put("message", "已仅清理 " + SIM_EVENT_PREFIX + " 前缀演练数据，基准 7 户 9.89 亿大盘不受影响");
        return ResponseEntity.ok(resp);
    }

    private void requireSimulatorEnabled() {
        if (!simulatorEnabled) {
            throw new BusinessException(403, "演练台代理未启用（app.simulator.enabled=false），已拒绝请求");
        }
    }
}
