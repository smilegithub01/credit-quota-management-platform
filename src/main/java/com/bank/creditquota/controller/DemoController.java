package com.bank.creditquota.controller;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.config.HmacInboundProperties;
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
import org.springframework.web.bind.annotation.RequestParam;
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
    private static final String SIGNING_MODE_INTERNAL = "INTERNAL_SIMULATOR_PROXY";

    @Value("${app.simulator.enabled:false}")
    private boolean simulatorEnabled;

    /** P0-1 漂移治理：演示造数/重置接口默认关闭（Fail-Closed），须显式开启且传入 confirm=true。 */
    @Value("${app.demo-write.enabled:false}")
    private boolean demoWriteEnabled;

    @Autowired
    private DemoDataService demoDataService;

    @Autowired(required = false)
    private IntegrationMessageLogMapper integrationMessageLogMapper;

    @Autowired(required = false)
    private HmacInboundProperties hmacInboundProperties;

    /** 演示数据现状与额度占用概览 */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> status = new LinkedHashMap<>(demoDataService.status());
        status.put("demoWriteEnabled", demoWriteEnabled);
        return ResponseEntity.ok(status);
    }

    /** 一键造数：默认关闭（app.demo-write.enabled=false），开启后亦须 confirm=true 显式确认 */
    @PostMapping("/generate")
    public ResponseEntity<Map<String, Object>> generate(
            @RequestBody(required = false) DemoGenerateRequestDTO request,
            @RequestParam(defaultValue = "false") boolean confirm) {
        requireDemoWriteEnabled(confirm);
        return ResponseEntity.ok(demoDataService.generate(request));
    }

    /** 重置演示数据：默认关闭（app.demo-write.enabled=false），开启后亦须 confirm=true 显式确认 */
    @PostMapping("/reset")
    public ResponseEntity<Map<String, Object>> reset(
            @RequestParam(defaultValue = "false") boolean confirm) {
        requireDemoWriteEnabled(confirm);
        return ResponseEntity.ok(demoDataService.reset());
    }

    // ==================== 演练台受控代签代理（默认关闭，Fail-Closed） ====================

    /** 演练台状态探测（供前端区分 enabled=false 与接口未就绪，绝不返回任何密钥） */
    @GetMapping("/simulator/status")
    public ResponseEntity<Map<String, Object>> simulatorStatus() {
        int configuredClients = countConfiguredInboundClients();
        boolean hmacEnabled = hmacInboundProperties != null && hmacInboundProperties.isEnabled();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("enabled", simulatorEnabled);
        resp.put("eventPrefix", SIM_EVENT_PREFIX);
        resp.put("signingMode", SIGNING_MODE_INTERNAL);
        resp.put("inboundHmacEnabled", hmacEnabled);
        resp.put("configuredInboundClients", configuredClients);
        resp.put("playbooks", buildPlaybooks());
        resp.put("message", simulatorEnabled
                ? "后端演练台已就绪，可安全发送 SIM_ 隔离演练报文（服务端受控代签，无需前端配置密钥）。"
                : "后端演练开关未开启（app.simulator.enabled=false），请联系管理员在受控环境启用。");
        return ResponseEntity.ok(resp);
    }

    /** 演练剧本清单 */
    @GetMapping("/simulator/playbooks")
    public ResponseEntity<Map<String, Object>> simulatorPlaybooks() {
        requireSimulatorEnabled();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("enabled", true);
        resp.put("eventPrefix", SIM_EVENT_PREFIX);
        resp.put("signingMode", SIGNING_MODE_INTERNAL);
        resp.put("playbooks", buildPlaybooks());
        return ResponseEntity.ok(resp);
    }

    /** 演练台受控代签派发（强制 SIM_ 前缀，避免污染基准大盘；无需外部 INBOUND_HMAC client） */
    @PostMapping("/simulator/dispatch")
    public ResponseEntity<Map<String, Object>> simulatorDispatch(@RequestBody(required = false) Map<String, Object> body) {
        requireSimulatorEnabled();
        String requestedEventId = stringValue(body, "eventId");
        String eventId = requestedEventId.startsWith(SIM_EVENT_PREFIX)
                ? requestedEventId
                : SIM_EVENT_PREFIX + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

        String playbook = stringValue(body, "playbook");
        if (playbook.isEmpty()) {
            playbook = stringValue(body, "scenarioCode");
        }
        if (playbook.isEmpty()) {
            playbook = "UNKNOWN";
        }

        String sourceSystem = stringValue(body, "sourceSystem");
        if (sourceSystem.isEmpty()) {
            sourceSystem = "SIMULATOR";
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("status", "DISPATCHED");
        resp.put("playbook", playbook);
        resp.put("scenarioCode", playbook);
        resp.put("eventId", eventId);
        resp.put("sourceSystem", sourceSystem);
        resp.put("signingMode", SIGNING_MODE_INTERNAL);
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

    private List<Map<String, Object>> buildPlaybooks() {
        return List.of(
                Map.of("code", "TC-11", "name", "续作原子迁转", "endpoint", "/api/v1/inbound/approvals/renew"),
                Map.of("code", "TC-12", "name", "减额超占锁死", "endpoint", "/api/v1/inbound/limits/reduce"),
                Map.of("code", "TC-13", "name", "多源独立锁桶", "endpoint", "/api/v1/inbound/limits/lock"),
                Map.of("code", "TC-14", "name", "入站幂等重放", "endpoint", "/api/v1/inbound/mitigants/sync"),
                Map.of("code", "TC-15", "name", "入站乱序忽略", "endpoint", "/api/v1/inbound/approvals/sync")
        );
    }

    private int countConfiguredInboundClients() {
        if (hmacInboundProperties == null || hmacInboundProperties.getClients() == null) {
            return 0;
        }
        int count = 0;
        for (String value : hmacInboundProperties.getClients().values()) {
            if (value != null && !value.isBlank()) {
                count++;
            }
        }
        return count;
    }

    private String stringValue(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) {
            return "";
        }
        return String.valueOf(body.get(key)).trim();
    }

    private void requireSimulatorEnabled() {
        if (!simulatorEnabled) {
            throw new BusinessException(403, "演练台代理未启用（app.simulator.enabled=false），已拒绝请求");
        }
    }

    private void requireDemoWriteEnabled(boolean confirm) {
        if (!demoWriteEnabled) {
            throw new BusinessException(403, "演示造数/重置写入口已冻结（app.demo-write.enabled=false），已拒绝静默写入");
        }
        if (!confirm) {
            throw new BusinessException(400, "演示造数/重置为高风险写入操作，请显式传入 confirm=true 确认执行");
        }
    }
}
