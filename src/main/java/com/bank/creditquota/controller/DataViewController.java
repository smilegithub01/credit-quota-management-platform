package com.bank.creditquota.controller;

import com.bank.creditquota.dto.PageResult;
import com.bank.creditquota.dto.UsageDetailDTO;
import com.bank.creditquota.service.DataViewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 分层数据视图接口：客户 / 批复 / 限额三层数据分别可查看，业务流水可筛选分页。
 */
@RestController
@RequestMapping("/api/v1/views")
public class DataViewController {

    @Autowired
    private DataViewService dataViewService;

    /** 三层数据一次返回（customers / approvals / quotas + quotaLevels + summary） */
    @GetMapping("/layers")
    public ResponseEntity<Map<String, Object>> layers(
            @RequestParam(required = false, defaultValue = "true") boolean includeDemo) {
        return ResponseEntity.ok(dataViewService.layers(true));
    }

    /** 集团维度：集团 → 成员客户逐层汇总 */
    @GetMapping("/groups")
    public ResponseEntity<Map<String, Object>> groups(
            @RequestParam(required = false, defaultValue = "true") boolean includeDemo) {
        return ResponseEntity.ok(dataViewService.groups(true));
    }

    /** 单一客户下钻：客户 → 批复 → 额度树 → 流水 */
    @GetMapping("/customers/{customerId}/drilldown")
    public ResponseEntity<Map<String, Object>> drilldown(
            @PathVariable("customerId") String customerId,
            @RequestParam(required = false, defaultValue = "true") boolean includeDemo) {
        return ResponseEntity.ok(dataViewService.drilldown(customerId, true));
    }

    /** 业务明细流水（多维筛选 + 分页） */
    @GetMapping("/usage-details")
    public ResponseEntity<PageResult<UsageDetailDTO>> usageDetails(
            @RequestParam(required = false) Long quotaId,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String transactionType,
            @RequestParam(required = false) String businessSystem,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return ResponseEntity.ok(dataViewService.usageDetails(
                quotaId, customerId, transactionType, businessSystem, keyword, pageNum, pageSize));
    }
}
