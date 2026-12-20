package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.PreflightCheckRequestDTO;
import com.bank.creditquota.dto.PreflightCheckResponseDTO;
import com.bank.creditquota.entity.PrecheckSnapshot;
import com.bank.creditquota.service.PrecheckExportService;
import com.bank.creditquota.service.PreflightCheckService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * 业务前试算、规则预检与核对单导出接口。
 * - 兼容原有 POST /api/v1/quotas/preflight-check
 * - 新增 POST /api/v1/outbound/precheck
 * - 新增 GET /api/v1/preflight/{snapshotNo}/export?format=html|csv|json（受 AuthFilter JWT 鉴权保护）
 */
@RestController
@RequestMapping("/api/v1")
public class PreflightCheckController {

    private final PreflightCheckService preflightCheckService;
    private final PrecheckExportService precheckExportService;

    @Autowired
    public PreflightCheckController(PreflightCheckService preflightCheckService,
                                    @Autowired(required = false) PrecheckExportService precheckExportService) {
        this.preflightCheckService = preflightCheckService;
        this.precheckExportService = precheckExportService;
    }

    public PreflightCheckController(PreflightCheckService preflightCheckService) {
        this(preflightCheckService, null);
    }

    @PostMapping("/quotas/preflight-check")
    public ApiResponse<PreflightCheckResponseDTO> preflightCheck(
            @Valid @RequestBody PreflightCheckRequestDTO request) {
        return ApiResponse.ok(preflightCheckService.check(request));
    }

    @PostMapping("/outbound/precheck")
    public ApiResponse<PreflightCheckResponseDTO> outboundPrecheck(
            @Valid @RequestBody PreflightCheckRequestDTO request) {
        return ApiResponse.ok(preflightCheckService.check(request));
    }

    @GetMapping("/preflight/{snapshotNo}/export")
    public ResponseEntity<byte[]> exportSnapshot(
            @PathVariable("snapshotNo") String snapshotNo,
            @RequestParam(value = "format", defaultValue = "html") String format) {
        if (precheckExportService == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("导出服务未就绪".getBytes(StandardCharsets.UTF_8));
        }
        PrecheckSnapshot snapshot = precheckExportService.getSnapshotOrNull(snapshotNo);
        if (snapshot == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(("未找到预检快照: " + snapshotNo).getBytes(StandardCharsets.UTF_8));
        }

        String normalized = format == null ? "html" : format.trim().toLowerCase();
        String safeFileBase = snapshot.getSnapshotNo().replaceAll("[^A-Za-z0-9._-]", "_");
        return switch (normalized) {
            case "html" -> ResponseEntity.ok()
                    .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + safeFileBase + ".html\"")
                    .body(precheckExportService.exportHtml(snapshot).getBytes(StandardCharsets.UTF_8));
            case "csv" -> ResponseEntity.ok()
                    .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeFileBase + ".csv\"")
                    .body(precheckExportService.exportCsv(snapshot).getBytes(StandardCharsets.UTF_8));
            case "json" -> ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeFileBase + ".json\"")
                    .body(precheckExportService.exportJson(snapshot).getBytes(StandardCharsets.UTF_8));
            default -> ResponseEntity.badRequest()
                    .body(("不支持的导出格式: " + normalized + "（仅支持 html / csv / json）")
                            .getBytes(StandardCharsets.UTF_8));
        };
    }
}
