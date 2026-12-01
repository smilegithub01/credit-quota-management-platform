package com.bank.creditquota.controller;

import com.bank.creditquota.dto.DemoGenerateRequestDTO;
import com.bank.creditquota.service.DemoDataService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 演示数据接口（业务系统模拟器）。
 *
 * <p>用于 demo 演示：一键生成"业务系统调额度接口造数据"的真实流水，
 * 以及一键重置演示数据。生产环境可整体关闭（不注册本控制器即可）。
 */
@RestController
@RequestMapping("/api/v1/demo")
public class DemoController {

    @Autowired
    private DemoDataService demoDataService;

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
}
