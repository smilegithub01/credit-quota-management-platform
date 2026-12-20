package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.common.UqmsErrorCode;
import com.bank.creditquota.config.HmacInboundAuthFilter;
import com.bank.creditquota.dto.QuotaRequestDTO;
import com.bank.creditquota.dto.QuotaResponseDTO;
import com.bank.creditquota.dto.mitigant.MitigantSyncRequest;
import com.bank.creditquota.dto.mitigant.MitigantSyncResult;
import com.bank.creditquota.entity.CreditLedgerTxn;
import com.bank.creditquota.entity.CreditNodeLock;
import com.bank.creditquota.entity.CreditQuota;
import com.bank.creditquota.enums.LedgerTxnType;
import com.bank.creditquota.enums.LockSource;
import com.bank.creditquota.mapper.CreditLedgerTxnMapper;
import com.bank.creditquota.mapper.CreditQuotaMapper;
import com.bank.creditquota.service.InboundEnvelopeService;
import com.bank.creditquota.service.LedgerSupport;
import com.bank.creditquota.service.LockBucketService;
import com.bank.creditquota.service.MitigantSyncService;
import com.bank.creditquota.service.UnifiedCreditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 入站集成控制器（挂载 /api/v1/inbound/**，受 HmacInboundAuthFilter 保护）。
 * 所有写操作均经过 InboundEnvelopeService 提供幂等重放（TC-14）与防乱序（TC-15）保护。
 */
@RestController
@RequestMapping("/api/v1/inbound")
public class InboundIntegrationController {

    private static final Set<String> SUPPORTED_OCCUPANCY_COMMANDS = Set.of(
            "PRE_OCCUPY", "CONFIRM", "DIRECT_CONFIRM", "RELEASE", "REPAY", "MARGIN_SETTLE"
    );

    private static final Set<String> RESERVED_EXEMPTION_TYPES = Set.of(
            "TEMP_OVERLIMIT", "CP_WAIVER", "MARGIN_WAIVER", "TENOR_EXTENSION", "RATE_EXCEPTION"
    );

    private final InboundEnvelopeService envelopeService;
    private final MitigantSyncService mitigantSyncService;
    private final LockBucketService lockBucketService;
    private final UnifiedCreditService unifiedCreditService;
    private final CreditQuotaMapper creditQuotaMapper;
    private final CreditLedgerTxnMapper creditLedgerTxnMapper;

    @Autowired
    public InboundIntegrationController(InboundEnvelopeService envelopeService,
                                        MitigantSyncService mitigantSyncService,
                                        LockBucketService lockBucketService,
                                        UnifiedCreditService unifiedCreditService,
                                        CreditQuotaMapper creditQuotaMapper,
                                        @Autowired(required = false) CreditLedgerTxnMapper creditLedgerTxnMapper) {
        this.envelopeService = envelopeService;
        this.mitigantSyncService = mitigantSyncService;
        this.lockBucketService = lockBucketService;
        this.unifiedCreditService = unifiedCreditService;
        this.creditQuotaMapper = creditQuotaMapper;
        this.creditLedgerTxnMapper = creditLedgerTxnMapper;
    }

    /** 1. 批复/节点/CP/串用同步占位与核心写入 */
    @PostMapping("/approvals/sync")
    public ResponseEntity<ApiResponse<Map<String, Object>>> syncApproval(@RequestBody Map<String, Object> body,
                                                                         HttpServletRequest request) {
        EnvelopeMeta meta = extractMeta(body, request, "APPROVAL_SYNC", stringVal(body, "approvalNo"));
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    String approvalNo = stringVal(body, "approvalNo");
                    if (approvalNo == null) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": approvalNo 不能为空");
                    }
                    Long quotaId = longVal(body, "quotaId");
                    if (quotaId != null) {
                        CreditQuota quota = creditQuotaMapper.selectById(quotaId);
                        if (quota == null) {
                            throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                                    UqmsErrorCode.B002.getCode() + ": " + UqmsErrorCode.B002.getMessage());
                        }
                        quota.setApprovalNo(approvalNo);
                        Long approvalId = longVal(body, "approvalId");
                        if (approvalId != null) {
                            quota.setApprovalId(approvalId);
                        }
                        if (meta.syncVersion != null) {
                            quota.setLastEventVersion(meta.syncVersion);
                        }
                        quota.setUpdatedTime(LocalDateTime.now());
                        creditQuotaMapper.updateById(quota);
                    }
                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("approvalNo", approvalNo);
                    resp.put("quotaId", quotaId);
                    resp.put("nodesCount", listSize(body.get("nodes")));
                    resp.put("cpsCount", listSize(body.get("cps")));
                    resp.put("crossRulesCount", listSize(body.get("crossRules")));
                    resp.put("message", "批复/节点/CP/串用同步已受理");
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 2. 续作原子迁转编排（TC-11） */
    @PostMapping("/approvals/renew")
    @Transactional(rollbackFor = Exception.class)
    public ResponseEntity<ApiResponse<Map<String, Object>>> renewApproval(@RequestBody Map<String, Object> body,
                                                                          HttpServletRequest request) {
        String refNo = firstNonBlank(stringVal(body, "newApprovalNo"), stringVal(body, "oldApprovalNo"));
        EnvelopeMeta meta = extractMeta(body, request, "APPROVAL_RENEW", refNo);
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    Long oldQuotaId = longVal(body, "oldQuotaId");
                    Long newQuotaId = longVal(body, "newQuotaId");
                    if (oldQuotaId == null || newQuotaId == null || oldQuotaId.equals(newQuotaId)) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": oldQuotaId 与 newQuotaId 必须有效且不同");
                    }
                    CreditQuota oldQuota = creditQuotaMapper.selectById(oldQuotaId);
                    CreditQuota newQuota = creditQuotaMapper.selectById(newQuotaId);
                    if (oldQuota == null || newQuota == null) {
                        throw new BusinessException(UqmsErrorCode.B002.getHttpStatus(),
                                UqmsErrorCode.B002.getCode() + ": 续作源额度或目标额度不存在");
                    }
                    LedgerSupport.ensureLedgerInitialized(oldQuota);
                    LedgerSupport.ensureLedgerInitialized(newQuota);

                    BigDecimal migrateAmt = decimalVal(body, "migrateAmount");
                    if (migrateAmt == null) {
                        migrateAmt = LedgerSupport.nz(oldQuota.getConfirmedNominal());
                    }
                    if (migrateAmt.compareTo(BigDecimal.ZERO) < 0) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": migrateAmount 不能为负数");
                    }

                    String oldBeforeSnap = LedgerSupport.snapshotJson(oldQuota);
                    String newBeforeSnap = LedgerSupport.snapshotJson(newQuota);

                    // 迁出旧节点
                    BigDecimal newOldConfirmedNom = LedgerSupport.nz(oldQuota.getConfirmedNominal()).subtract(migrateAmt).max(BigDecimal.ZERO);
                    BigDecimal newOldConfirmedExp = LedgerSupport.nz(oldQuota.getConfirmedExposure()).subtract(migrateAmt).max(BigDecimal.ZERO);
                    oldQuota.setConfirmedNominal(newOldConfirmedNom);
                    oldQuota.setConfirmedExposure(newOldConfirmedExp);
                    oldQuota.setUsedQuota(newOldConfirmedNom);
                    LedgerSupport.refreshDerivedFields(oldQuota);
                    oldQuota.setQuotaStatus("REPLACED");
                    oldQuota.setUpdatedTime(LocalDateTime.now());
                    saveQuotaVersioned(oldQuota);

                    // 迁入新节点
                    BigDecimal newTargetConfirmedNom = LedgerSupport.nz(newQuota.getConfirmedNominal()).add(migrateAmt);
                    BigDecimal newTargetConfirmedExp = LedgerSupport.nz(newQuota.getConfirmedExposure()).add(migrateAmt);
                    newQuota.setConfirmedNominal(newTargetConfirmedNom);
                    newQuota.setConfirmedExposure(newTargetConfirmedExp);
                    newQuota.setUsedQuota(newTargetConfirmedNom);
                    LedgerSupport.refreshDerivedFields(newQuota);
                    if (LedgerSupport.isNonRevolving(newQuota)) {
                        newQuota.setCumulativeDrawnNominal(
                                LedgerSupport.nz(newQuota.getCumulativeDrawnNominal()).max(newTargetConfirmedNom));
                        newQuota.setCumulativeDrawnExposure(
                                LedgerSupport.nz(newQuota.getCumulativeDrawnExposure()).max(newTargetConfirmedExp));
                    }
                    newQuota.setAvailableExposure(LedgerSupport.computeAvailableExposure(newQuota));
                    newQuota.setUpdatedTime(LocalDateTime.now());
                    saveQuotaVersioned(newQuota);

                    String operator = firstNonBlank(stringVal(body, "operator"), meta.sourceSystem);
                    if (creditLedgerTxnMapper != null) {
                        creditLedgerTxnMapper.insert(LedgerSupport.buildLedgerTxn(
                                oldQuota, null, meta.sourceSystem, meta.eventId + ":OUT", refNo,
                                LedgerTxnType.RENEWAL_MIGRATE, migrateAmt.negate(), BigDecimal.ZERO, migrateAmt.negate(),
                                oldBeforeSnap, LedgerSupport.snapshotJson(oldQuota), operator, "续作迁出至 quotaId=" + newQuotaId));
                        creditLedgerTxnMapper.insert(LedgerSupport.buildLedgerTxn(
                                newQuota, null, meta.sourceSystem, meta.eventId + ":IN", refNo,
                                LedgerTxnType.RENEWAL_MIGRATE, migrateAmt, BigDecimal.ZERO, migrateAmt,
                                newBeforeSnap, LedgerSupport.snapshotJson(newQuota), operator, "续作迁入自 quotaId=" + oldQuotaId));
                    }

                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("oldQuotaId", oldQuotaId);
                    resp.put("newQuotaId", newQuotaId);
                    resp.put("migratedAmount", migrateAmt);
                    resp.put("oldQuotaStatus", oldQuota.getQuotaStatus());
                    resp.put("newQuotaStatus", newQuota.getQuotaStatus());
                    resp.put("message", "续作原子迁转完成");
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 3. 减额超占锁死 LIMIT_REDUCTION_LOCK（TC-12） */
    @PostMapping("/limits/reduce")
    public ResponseEntity<ApiResponse<Map<String, Object>>> reduceLimit(@RequestBody Map<String, Object> body,
                                                                        HttpServletRequest request) {
        String refNo = firstNonBlank(stringVal(body, "sourceRefNo"), stringVal(body, "quotaId"));
        EnvelopeMeta meta = extractMeta(body, request, "LIMIT_REDUCE", refNo);
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    Long quotaId = longVal(body, "quotaId");
                    BigDecimal newTotalQuota = decimalVal(body, "newTotalQuota");
                    if (quotaId == null || newTotalQuota == null) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": quotaId 与 newTotalQuota 不能为空");
                    }
                    String operator = firstNonBlank(stringVal(body, "operator"), meta.sourceSystem);
                    String reason = stringVal(body, "reason");
                    CreditQuota updated = lockBucketService.applyLimitReductionLock(
                            quotaId, newTotalQuota, refNo, operator, reason);

                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("quotaId", updated.getQuotaId());
                    resp.put("totalQuota", updated.getTotalQuota());
                    resp.put("nominalOccupied", updated.getNominalOccupied());
                    resp.put("nominalOverLimitAmt", updated.getNominalOverLimitAmt());
                    resp.put("availableQuota", updated.getAvailableQuota());
                    resp.put("quotaStatus", updated.getQuotaStatus());
                    resp.put("overOccupiedLocked", "FROZEN".equalsIgnoreCase(updated.getQuotaStatus())
                            && LedgerSupport.isOverOccupied(updated));
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 4. 多源独立锁桶上锁/解锁（TC-13） */
    @PostMapping("/limits/lock")
    public ResponseEntity<ApiResponse<Map<String, Object>>> manageLock(@RequestBody Map<String, Object> body,
                                                                       HttpServletRequest request) {
        String refNo = firstNonBlank(stringVal(body, "sourceRefNo"), stringVal(body, "quotaId"));
        EnvelopeMeta meta = extractMeta(body, request, "LIMIT_LOCK", refNo);
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    Long quotaId = longVal(body, "quotaId");
                    String action = firstNonBlank(stringVal(body, "action"), "LOCK").toUpperCase();
                    String lockSourceRaw = stringVal(body, "lockSource");
                    if (quotaId == null || lockSourceRaw == null) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": quotaId 与 lockSource 不能为空");
                    }
                    LockSource lockSource;
                    try {
                        lockSource = LockSource.valueOf(lockSourceRaw.trim().toUpperCase());
                    } catch (IllegalArgumentException e) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": 非法 lockSource=" + lockSourceRaw);
                    }
                    String operator = firstNonBlank(stringVal(body, "operator"), meta.sourceSystem);
                    String reason = stringVal(body, "reason");
                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("quotaId", quotaId);
                    resp.put("action", action);
                    resp.put("lockSource", lockSource.name());
                    resp.put("sourceRefNo", refNo);

                    if ("LOCK".equals(action)) {
                        CreditNodeLock lock = lockBucketService.lock(
                                quotaId, lockSource, refNo, stringVal(body, "lockScope"), reason, operator);
                        resp.put("lockId", lock.getLockId());
                        resp.put("lockStatus", lock.getLockStatus());
                    } else if ("UNLOCK".equals(action)) {
                        boolean restored = lockBucketService.unlock(quotaId, lockSource, refNo, operator, reason);
                        resp.put("restoredToActive", restored);
                    } else {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": action 仅支持 LOCK 或 UNLOCK");
                    }
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 5. 占用命令路由（PRE_OCCUPY / CONFIRM / DIRECT_CONFIRM / RELEASE / REPAY / MARGIN_SETTLE） */
    @PostMapping("/occupancies/command")
    public ResponseEntity<ApiResponse<Map<String, Object>>> occupancyCommand(@RequestBody Map<String, Object> body,
                                                                             HttpServletRequest request) {
        String command = stringVal(body, "command");
        String refNo = firstNonBlank(stringVal(body, "businessRefNo"), stringVal(body, "transactionId"));
        EnvelopeMeta meta = extractMeta(body, request, "OCCUPANCY_" + (command == null ? "UNKNOWN" : command.toUpperCase()), refNo);
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    if (command == null || !SUPPORTED_OCCUPANCY_COMMANDS.contains(command.trim().toUpperCase())) {
                        throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": command 仅支持 " + SUPPORTED_OCCUPANCY_COMMANDS);
                    }
                    String normalizedCmd = command.trim().toUpperCase();
                    QuotaRequestDTO dto = buildQuotaRequestDto(body, meta.sourceSystem, refNo);

                    QuotaResponseDTO serviceResp = switch (normalizedCmd) {
                        case "PRE_OCCUPY" -> unifiedCreditService.preOccupyQuota(dto);
                        case "CONFIRM", "DIRECT_CONFIRM" -> unifiedCreditService.occupyQuota(dto);
                        case "RELEASE", "REPAY" -> unifiedCreditService.releaseQuota(dto);
                        case "MARGIN_SETTLE" -> unifiedCreditService.marginSettle(dto);
                        default -> throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                UqmsErrorCode.B001.getCode() + ": 不支持的命令 " + normalizedCmd);
                    };

                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("command", normalizedCmd);
                    resp.put("businessRefNo", refNo);
                    resp.put("result", serviceResp);
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 6. 低风险缓释品同步（接入 PR-3 MitigantSyncService） */
    @PostMapping("/mitigants/sync")
    public ResponseEntity<ApiResponse<Map<String, Object>>> syncMitigant(@RequestBody MitigantSyncRequest body,
                                                                         HttpServletRequest request) {
        String refNo = body == null ? null : firstNonBlank(body.getExternalRefNo(), body.getMitigantNo());
        String sourceSystem = headerOrAttr(request, HmacInboundAuthFilter.HEADER_SOURCE_SYSTEM,
                HmacInboundAuthFilter.ATTR_SOURCE_SYSTEM, "EXTERNAL_MITIGANT");
        String eventId = headerOrAttr(request, HmacInboundAuthFilter.HEADER_EVENT_ID,
                HmacInboundAuthFilter.ATTR_EVENT_ID, null);
        if (eventId == null) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 缺少 X-Event-Id");
        }
        Long syncVersion = body == null ? null : null;
        Map<String, Object> result = envelopeService.execute(
                sourceSystem, eventId, "MITIGANT_SYNC", refNo, syncVersion, body,
                () -> {
                    MitigantSyncResult syncResult = mitigantSyncService.syncMitigant(body);
                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("syncResult", syncResult);
                    resp.put("status", syncResult.getStatus());
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 7. 外部预警信号：硬信号挂 EWS_HARD 锁桶，软信号记录建议 */
    @PostMapping("/ews/signals")
    public ResponseEntity<ApiResponse<Map<String, Object>>> ingestEwsSignal(@RequestBody Map<String, Object> body,
                                                                            HttpServletRequest request) {
        String refNo = firstNonBlank(stringVal(body, "signalNo"), stringVal(body, "sourceRefNo"));
        EnvelopeMeta meta = extractMeta(body, request, "EWS_SIGNAL", refNo);
        Map<String, Object> result = envelopeService.execute(
                meta.sourceSystem, meta.eventId, meta.eventType, meta.businessRefNo, meta.syncVersion, body,
                () -> {
                    Long quotaId = longVal(body, "quotaId");
                    String severity = firstNonBlank(stringVal(body, "severity"), "SOFT").toUpperCase();
                    String signalMsg = firstNonBlank(stringVal(body, "message"), "外部预警信号");
                    Map<String, Object> resp = new LinkedHashMap<>();
                    resp.put("quotaId", quotaId);
                    resp.put("severity", severity);
                    resp.put("signalNo", refNo);
                    if ("HARD".equals(severity)) {
                        if (quotaId == null) {
                            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                                    UqmsErrorCode.B001.getCode() + ": HARD 预警信号必须提供 quotaId");
                        }
                        CreditNodeLock lock = lockBucketService.lock(
                                quotaId, LockSource.EWS_HARD, refNo, "NEW_OCCUPY", signalMsg, meta.sourceSystem);
                        resp.put("actionTaken", "LOCKED_EWS_HARD");
                        resp.put("lockId", lock.getLockId());
                    } else {
                        resp.put("actionTaken", "ADVISORY_RECORDED");
                        resp.put("advisory", "软预警信号已记录建议，不触发硬冻结：" + signalMsg);
                    }
                    return resp;
                });
        return ResponseEntity.ok(ApiResponse.ok(result));
    }

    /** 8. 例外豁免同步（仅路由与枚举预留，返回明确未启用提示） */
    @PostMapping("/exemptions/sync")
    public ResponseEntity<ApiResponse<Map<String, Object>>> syncExemption(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("enabled", false);
        resp.put("status", "NOT_ENABLED");
        resp.put("reservedExemptionTypes", RESERVED_EXEMPTION_TYPES);
        resp.put("message", "例外豁免同步接口当前仅作路由与枚举预留，尚未启用（Batch 2 接入）");
        return ResponseEntity.ok(ApiResponse.ok(resp));
    }

    private void saveQuotaVersioned(CreditQuota quota) {
        if (quota.getVersion() == null) {
            quota.setVersion(0);
        }
        int updated = creditQuotaMapper.updateByIdWithVersion(quota);
        if (updated == 0) {
            throw new BusinessException(UqmsErrorCode.B024.getHttpStatus(),
                    UqmsErrorCode.B024.getCode() + ": " + UqmsErrorCode.B024.getMessage());
        }
        quota.setVersion(quota.getVersion() + 1);
    }

    private QuotaRequestDTO buildQuotaRequestDto(Map<String, Object> body, String sourceSystem, String refNo) {
        QuotaRequestDTO dto = new QuotaRequestDTO();
        dto.setQuotaId(longVal(body, "quotaId"));
        dto.setCustomerId(stringVal(body, "customerId"));
        dto.setQuotaType(stringVal(body, "quotaType"));
        dto.setAmount(decimalVal(body, "amount"));
        dto.setCurrency(firstNonBlank(stringVal(body, "currency"), "CNY"));
        dto.setBusinessSystem(firstNonBlank(stringVal(body, "businessSystem"), sourceSystem));
        dto.setReferenceId(refNo);
        dto.setCreatedBy(firstNonBlank(stringVal(body, "operator"), sourceSystem));
        dto.setRemarks(stringVal(body, "reason"));
        return dto;
    }

    private EnvelopeMeta extractMeta(Map<String, Object> body,
                                     HttpServletRequest request,
                                     String defaultEventType,
                                     String defaultBizRef) {
        String sourceSystem = headerOrAttr(request, HmacInboundAuthFilter.HEADER_SOURCE_SYSTEM,
                HmacInboundAuthFilter.ATTR_SOURCE_SYSTEM, stringVal(body, "sourceSystem"));
        String eventId = headerOrAttr(request, HmacInboundAuthFilter.HEADER_EVENT_ID,
                HmacInboundAuthFilter.ATTR_EVENT_ID, stringVal(body, "eventId"));
        String eventType = firstNonBlank(stringVal(body, "eventType"), defaultEventType);
        String businessRefNo = firstNonBlank(stringVal(body, "businessRefNo"), defaultBizRef);
        Long syncVersion = longVal(body, "syncVersion");
        return new EnvelopeMeta(sourceSystem, eventId, eventType, businessRefNo, syncVersion);
    }

    private String headerOrAttr(HttpServletRequest request, String headerName, String attrName, String fallback) {
        if (request != null) {
            Object attr = request.getAttribute(attrName);
            if (attr instanceof String s && !s.isBlank()) {
                return s.trim();
            }
            String header = request.getHeader(headerName);
            if (header != null && !header.isBlank()) {
                return header.trim();
            }
        }
        return (fallback == null || fallback.isBlank()) ? null : fallback.trim();
    }

    private String stringVal(Map<String, Object> map, String key) {
        if (map == null || map.get(key) == null) {
            return null;
        }
        String s = String.valueOf(map.get(key)).trim();
        return s.isEmpty() ? null : s;
    }

    private Long longVal(Map<String, Object> map, String key) {
        String s = stringVal(map, key);
        if (s == null) {
            return null;
        }
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 字段 " + key + " 需为整数");
        }
    }

    private BigDecimal decimalVal(Map<String, Object> map, String key) {
        String s = stringVal(map, key);
        if (s == null) {
            return null;
        }
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            throw new BusinessException(UqmsErrorCode.B001.getHttpStatus(),
                    UqmsErrorCode.B001.getCode() + ": 字段 " + key + " 需为数字");
        }
    }

    private int listSize(Object obj) {
        return obj instanceof List<?> list ? list.size() : 0;
    }

    private String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        if (b != null && !b.isBlank()) {
            return b.trim();
        }
        return null;
    }

    private record EnvelopeMeta(String sourceSystem, String eventId, String eventType,
                                String businessRefNo, Long syncVersion) {
    }
}
