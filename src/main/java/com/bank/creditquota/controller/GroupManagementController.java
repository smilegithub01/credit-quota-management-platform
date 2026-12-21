package com.bank.creditquota.controller;

import com.bank.creditquota.service.GroupQuotaClosureService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 集团客户与集团额度闭环接口（独立控制器，零侵入既有 UnifiedCreditController）。
 */
@RestController
@RequestMapping("/api/v1/groups")
public class GroupManagementController {

    private final GroupQuotaClosureService groupQuotaClosureService;

    @Autowired
    public GroupManagementController(GroupQuotaClosureService groupQuotaClosureService) {
        this.groupQuotaClosureService = groupQuotaClosureService;
    }

    /** 获取可选择的集团母体列表（默认含演练集团可选参数） */
    @GetMapping("/options")
    public ResponseEntity<List<Map<String, Object>>> groupOptions(
            @RequestParam(defaultValue = "false") boolean includeDemo) {
        return ResponseEntity.ok(groupQuotaClosureService.listGroupOptions(includeDemo));
    }

    /** 获取客户集团角色映射（GROUP / MEMBER / SINGLE 与所属集团） */
    @GetMapping("/customer-roles")
    public ResponseEntity<Map<String, Map<String, Object>>> customerRoles(
            @RequestParam(defaultValue = "true") boolean includeDemo) {
        return ResponseEntity.ok(groupQuotaClosureService.buildCustomerRoleMap(includeDemo));
    }

    /** 维护企业客户所属集团（parentCustomerId 为空表示设为独立客户） */
    @PutMapping("/members/{childCustomerId}")
    public ResponseEntity<Map<String, Object>> bindMemberGroup(
            @PathVariable("childCustomerId") String childCustomerId,
            @RequestBody Map<String, Object> body) {
        try {
            String parentCustomerId = body != null && body.get("parentCustomerId") != null
                    ? String.valueOf(body.get("parentCustomerId")) : null;
            String relationshipType = body != null && body.get("relationshipType") != null
                    ? String.valueOf(body.get("relationshipType")) : "CONTROL";
            Double controlRatio = null;
            if (body != null && body.get("controlRatio") != null && !String.valueOf(body.get("controlRatio")).isBlank()) {
                controlRatio = Double.parseDouble(String.valueOf(body.get("controlRatio")));
            }
            return ResponseEntity.ok(groupQuotaClosureService.attachOrDetachMember(
                    childCustomerId, parentCustomerId, relationshipType, controlRatio));
        } catch (IllegalArgumentException e) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("code", 400);
            err.put("message", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    /** 集团额度创建/挂接前置校验（超限硬拦截返回清晰中文原因） */
    @PostMapping("/quotas/validate")
    public ResponseEntity<Map<String, Object>> validateGroupQuota(@RequestBody Map<String, Object> body) {
        String customerId = body != null && body.get("customerId") != null
                ? String.valueOf(body.get("customerId")) : null;
        String quotaLevel = body != null && body.get("quotaLevel") != null
                ? String.valueOf(body.get("quotaLevel")) : null;
        Long parentQuotaId = null;
        if (body != null && body.get("parentQuotaId") != null && !String.valueOf(body.get("parentQuotaId")).isBlank()) {
            parentQuotaId = Long.parseLong(String.valueOf(body.get("parentQuotaId")));
        }
        BigDecimal requestedUsedAmt = BigDecimal.ZERO;
        if (body != null && body.get("requestedUsedAmt") != null && !String.valueOf(body.get("requestedUsedAmt")).isBlank()) {
            requestedUsedAmt = new BigDecimal(String.valueOf(body.get("requestedUsedAmt")));
        }
        Map<String, Object> res = groupQuotaClosureService.validateGroupQuota(
                customerId, quotaLevel, parentQuotaId, requestedUsedAmt);
        if (Boolean.TRUE.equals(res.get("allowed"))) {
            return ResponseEntity.ok(res);
        }
        return ResponseEntity.badRequest().body(res);
    }
}
