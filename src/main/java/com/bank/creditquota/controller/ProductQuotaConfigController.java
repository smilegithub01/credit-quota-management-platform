package com.bank.creditquota.controller;

import com.bank.creditquota.common.ApiResponse;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.service.ProductQuotaConfigService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 产品额度配置化接口：支持产品维度额度规则（循环属性、单笔上限、适用层级、默认期限、启停等）动态维护
 */
@RestController
@RequestMapping("/api/v1/product-quotas")
public class ProductQuotaConfigController {

    private final ProductQuotaConfigService productQuotaConfigService;

    public ProductQuotaConfigController(ProductQuotaConfigService productQuotaConfigService) {
        this.productQuotaConfigService = productQuotaConfigService;
    }

    @GetMapping
    public ApiResponse<List<ProductQuotaConfigDTO>> listAll(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String status) {
        return ApiResponse.ok(productQuotaConfigService.listAll(keyword, category, status));
    }

    @GetMapping("/active")
    public ApiResponse<List<ProductQuotaConfigDTO>> listActive() {
        return ApiResponse.ok(productQuotaConfigService.listActive());
    }

    @GetMapping("/{productCode}")
    public ApiResponse<ProductQuotaConfigDTO> getByCode(@PathVariable String productCode) {
        return ApiResponse.ok(productQuotaConfigService.getByCode(productCode));
    }

    @PostMapping
    public ApiResponse<ProductQuotaConfigDTO> create(@RequestBody ProductQuotaConfigDTO dto) {
        return ApiResponse.ok(productQuotaConfigService.saveOrUpdate(dto, true));
    }

    @PutMapping("/{productCode}")
    public ApiResponse<ProductQuotaConfigDTO> update(@PathVariable String productCode,
                                                     @RequestBody ProductQuotaConfigDTO dto) {
        dto.setProductCode(productCode);
        return ApiResponse.ok(productQuotaConfigService.saveOrUpdate(dto, false));
    }

    @PatchMapping("/{productCode}/status")
    public ApiResponse<ProductQuotaConfigDTO> updateStatus(@PathVariable String productCode,
                                                           @RequestBody Map<String, String> body) {
        return ApiResponse.ok(productQuotaConfigService.updateStatus(productCode, body.get("status")));
    }

    @DeleteMapping("/{productCode}")
    public ApiResponse<Void> delete(@PathVariable String productCode) {
        productQuotaConfigService.deleteByCode(productCode);
        return ApiResponse.ok(null);
    }
}
