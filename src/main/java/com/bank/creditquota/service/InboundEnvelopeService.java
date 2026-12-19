package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.entity.IntegrationMessageLog;
import com.bank.creditquota.mapper.IntegrationMessageLogMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 入站消息幂等与防乱序信封服务（t_integration_message_log）。
 *
 * <p>核心语义：</p>
 * <ul>
 *   <li>TC-14 幂等重放：相同 (source_system, event_id) 重复到达且历史已处理完成时，
 *       直接回放缓存结果并标记 idempotentReplay=true，绝不重复记账。</li>
 *   <li>TC-15 乱序忽略：携带 sync_version 且同一 (source_system, event_type, business_ref_no)
 *       已存在更高版本 PROCESSED 记录时，记录 IGNORED_STALE 并返回 status=OUT_OF_ORDER_IGNORED。</li>
 * </ul>
 */
@Service
public class InboundEnvelopeService {

    private static final Logger log = LoggerFactory.getLogger(InboundEnvelopeService.class);

    public static final String STATUS_RECEIVED = "RECEIVED";
    public static final String STATUS_PROCESSED = "PROCESSED";
    public static final String STATUS_IGNORED_STALE = "IGNORED_STALE";
    public static final String STATUS_OUT_OF_ORDER_IGNORED = "OUT_OF_ORDER_IGNORED";
    public static final String STATUS_FAILED = "FAILED";

    private static final HexFormat HEX_FORMAT = HexFormat.of();

    private final IntegrationMessageLogMapper messageLogMapper;
    private final ObjectMapper objectMapper;

    @Autowired
    public InboundEnvelopeService(IntegrationMessageLogMapper messageLogMapper,
                                  @Autowired(required = false) ObjectMapper objectMapper) {
        this.messageLogMapper = messageLogMapper;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    /**
     * 以幂等与防乱序信封包裹执行入站业务处理器。
     */
    public Map<String, Object> execute(String sourceSystem,
                                       String eventId,
                                       String eventType,
                                       String businessRefNo,
                                       Long syncVersion,
                                       Object payload,
                                       Supplier<Map<String, Object>> handler) {
        if (sourceSystem == null || sourceSystem.isBlank() || eventId == null || eventId.isBlank()) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": sourceSystem 与 eventId 不能为空");
        }
        String src = sourceSystem.trim();
        String evtId = eventId.trim();
        String evtType = (eventType == null || eventType.isBlank()) ? "UNKNOWN" : eventType.trim();
        String refNo = (businessRefNo == null || businessRefNo.isBlank()) ? null : businessRefNo.trim();
        long version = syncVersion == null ? 0L : syncVersion;
        String payloadJson = toJsonSafe(payload);
        String digest = sha256Hex(payloadJson);

        // 1. 幂等查重（TC-14）
        IntegrationMessageLog existing = messageLogMapper.selectBySourceAndEventId(src, evtId);
        if (existing != null) {
            if (STATUS_PROCESSED.equalsIgnoreCase(existing.getProcessStatus())) {
                Map<String, Object> replay = parseResponseMap(existing.getResponseJson());
                replay.put("idempotentReplay", true);
                replay.put("sourceSystem", src);
                replay.put("eventId", evtId);
                replay.putIfAbsent("status", STATUS_PROCESSED);
                log.info("Inbound idempotent replay: sourceSystem={}, eventId={}, eventType={}", src, evtId, evtType);
                return replay;
            }
            if (STATUS_IGNORED_STALE.equalsIgnoreCase(existing.getProcessStatus())) {
                Map<String, Object> replay = parseResponseMap(existing.getResponseJson());
                replay.put("idempotentReplay", true);
                replay.put("status", STATUS_OUT_OF_ORDER_IGNORED);
                replay.put("sourceSystem", src);
                replay.put("eventId", evtId);
                return replay;
            }
            if (STATUS_RECEIVED.equalsIgnoreCase(existing.getProcessStatus())) {
                throw new BusinessException(UqmsErrorCode.B010.getHttpStatus(),
                        UqmsErrorCode.B010.getCode() + ": 相同事件正在处理中，请稍后重试");
            }
        }

        // 2. 防乱序检查（TC-15）
        if (syncVersion != null && refNo != null) {
            Long maxProcessedVersion = messageLogMapper.selectMaxProcessedVersion(src, evtType, refNo);
            if (maxProcessedVersion != null && version < maxProcessedVersion) {
                Map<String, Object> ignoredResp = new LinkedHashMap<>();
                ignoredResp.put("status", STATUS_OUT_OF_ORDER_IGNORED);
                ignoredResp.put("idempotentReplay", false);
                ignoredResp.put("sourceSystem", src);
                ignoredResp.put("eventId", evtId);
                ignoredResp.put("eventType", evtType);
                ignoredResp.put("businessRefNo", refNo);
                ignoredResp.put("syncVersion", version);
                ignoredResp.put("currentMaxVersion", maxProcessedVersion);
                ignoredResp.put("message", "收到乱序旧版本事件，已安全忽略");

                IntegrationMessageLog staleLog = new IntegrationMessageLog();
                staleLog.setSourceSystem(src);
                staleLog.setEventId(evtId);
                staleLog.setEventType(evtType);
                staleLog.setSyncVersion(version);
                staleLog.setBusinessRefNo(refNo);
                staleLog.setRequestDigest(digest);
                staleLog.setPayloadJson(payloadJson);
                staleLog.setProcessStatus(STATUS_IGNORED_STALE);
                staleLog.setResponseJson(toJsonSafe(ignoredResp));
                staleLog.setReceivedTime(LocalDateTime.now());
                staleLog.setProcessedTime(LocalDateTime.now());
                messageLogMapper.insert(staleLog);

                log.info("Inbound out-of-order ignored: sourceSystem={}, eventId={}, version={}, maxVersion={}",
                        src, evtId, version, maxProcessedVersion);
                return ignoredResp;
            }
        }

        // 3. 写入 RECEIVED 信封记录
        IntegrationMessageLog msgLog = new IntegrationMessageLog();
        msgLog.setSourceSystem(src);
        msgLog.setEventId(evtId);
        msgLog.setEventType(evtType);
        msgLog.setSyncVersion(version);
        msgLog.setBusinessRefNo(refNo);
        msgLog.setRequestDigest(digest);
        msgLog.setPayloadJson(payloadJson);
        msgLog.setProcessStatus(STATUS_RECEIVED);
        msgLog.setReceivedTime(LocalDateTime.now());
        messageLogMapper.insert(msgLog);

        // 4. 执行业务处理器并回填结果
        try {
            Map<String, Object> rawResult = handler.get();
            Map<String, Object> result = rawResult == null ? new LinkedHashMap<>() : new LinkedHashMap<>(rawResult);
            result.putIfAbsent("status", STATUS_PROCESSED);
            result.put("idempotentReplay", false);
            result.put("sourceSystem", src);
            result.put("eventId", evtId);
            result.put("syncVersion", version);

            msgLog.setProcessStatus(STATUS_PROCESSED);
            msgLog.setResponseJson(toJsonSafe(result));
            msgLog.setProcessedTime(LocalDateTime.now());
            messageLogMapper.updateProcessResult(msgLog);
            return result;
        } catch (RuntimeException ex) {
            msgLog.setProcessStatus(STATUS_FAILED);
            msgLog.setErrorMessage(truncate(ex.getMessage(), 950));
            msgLog.setProcessedTime(LocalDateTime.now());
            messageLogMapper.updateProcessResult(msgLog);
            throw ex;
        }
    }

    private String toJsonSafe(Object obj) {
        if (obj == null) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Map<String, Object> parseResponseMap(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    private String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HEX_FORMAT.formatHex(md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
