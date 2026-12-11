package com.bank.creditquota.service;

import com.bank.creditquota.common.BusinessException;
import com.bank.creditquota.dto.ProductQuotaConfigDTO;
import com.bank.creditquota.entity.SysParamConfig;
import com.bank.creditquota.mapper.SysParamConfigMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 产品额度配置化服务：基于 t_sys_param_config (paramGroup = PRODUCT_QUOTA) 持久化产品额度规则，
 * 并在尚未落库时提供银行标准授信产品默认配置目录。
 */
@Service
public class ProductQuotaConfigService {

    private static final Logger log = LoggerFactory.getLogger(ProductQuotaConfigService.class);
    public static final String PARAM_GROUP = "PRODUCT_QUOTA";

    private final SysParamConfigMapper sysParamConfigMapper;
    private final ObjectMapper objectMapper;

    public ProductQuotaConfigService(SysParamConfigMapper sysParamConfigMapper) {
        this.sysParamConfigMapper = sysParamConfigMapper;
        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());
        this.objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public List<ProductQuotaConfigDTO> listAll(String keyword, String category, String status) {
        List<ProductQuotaConfigDTO> all = loadAllMerged();
        List<ProductQuotaConfigDTO> result = new ArrayList<>();
        String kw = keyword != null ? keyword.trim().toLowerCase() : null;
        for (ProductQuotaConfigDTO item : all) {
            if (kw != null && !kw.isEmpty()) {
                String code = item.getProductCode() != null ? item.getProductCode().toLowerCase() : "";
                String name = item.getProductName() != null ? item.getProductName().toLowerCase() : "";
                if (!code.contains(kw) && !name.contains(kw)) {
                    continue;
                }
            }
            if (category != null && !category.isBlank() && !category.equals(item.getCategory())) {
                continue;
            }
            if (status != null && !status.isBlank() && !status.equals(item.getStatus())) {
                continue;
            }
            result.add(item);
        }
        return result;
    }

    public List<ProductQuotaConfigDTO> listActive() {
        return listAll(null, null, "ACTIVE");
    }

    public ProductQuotaConfigDTO getByCode(String productCode) {
        if (productCode == null || productCode.isBlank()) {
            return null;
        }
        return loadAllMerged().stream()
                .filter(p -> productCode.equals(p.getProductCode()))
                .findFirst()
                .orElse(null);
    }

    public ProductQuotaConfigDTO saveOrUpdate(ProductQuotaConfigDTO dto, boolean isCreate) {
        if (dto.getProductCode() == null || dto.getProductCode().isBlank()) {
            throw new BusinessException("产品代码不能为空");
        }
        if (dto.getProductName() == null || dto.getProductName().isBlank()) {
            throw new BusinessException("产品名称不能为空");
        }
        String code = dto.getProductCode().trim().toUpperCase();
        dto.setProductCode(code);
        if (dto.getMaxSingleRatio() != null &&
                (dto.getMaxSingleRatio().compareTo(BigDecimal.ZERO) <= 0
                        || dto.getMaxSingleRatio().compareTo(BigDecimal.ONE) > 0)) {
            throw new BusinessException("单笔上限比例必须在 (0, 1] 之间");
        }
        if (dto.getDefaultTermMonths() == null || dto.getDefaultTermMonths() <= 0) {
            dto.setDefaultTermMonths(12);
        }
        if (dto.getStatus() == null || dto.getStatus().isBlank()) {
            dto.setStatus("ACTIVE");
        }
        if (dto.getSortOrder() == null) {
            dto.setSortOrder(100);
        }
        if (dto.getApplicableLevels() == null || dto.getApplicableLevels().isEmpty()) {
            dto.setApplicableLevels(List.of("CUSTOMER", "PRODUCT"));
        }
        dto.setUpdatedTime(LocalDateTime.now());

        SysParamConfig existing = sysParamConfigMapper.selectByCode(paramCodeKey(code));
        if (isCreate && existing != null) {
            throw new BusinessException("产品代码已存在: " + code);
        }

        String json;
        try {
            json = objectMapper.writeValueAsString(dto);
        } catch (Exception e) {
            throw new BusinessException("序列化产品配置失败: " + e.getMessage());
        }

        if (existing == null) {
            SysParamConfig record = new SysParamConfig();
            record.setParamId("PQ_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
            record.setParamGroup(PARAM_GROUP);
            record.setParamCode(paramCodeKey(code));
            record.setParamName(dto.getProductName());
            record.setParamValue(json);
            record.setParamDesc(dto.getDescription());
            record.setDataType("JSON");
            record.setStatus(dto.getStatus());
            record.setSortOrder(dto.getSortOrder());
            record.setCreatedBy("SYSTEM");
            record.setCreatedTime(LocalDateTime.now());
            record.setUpdatedTime(LocalDateTime.now());
            sysParamConfigMapper.insert(record);
        } else {
            existing.setParamName(dto.getProductName());
            existing.setParamValue(json);
            existing.setParamDesc(dto.getDescription());
            existing.setStatus(dto.getStatus());
            existing.setSortOrder(dto.getSortOrder());
            existing.setUpdatedTime(LocalDateTime.now());
            sysParamConfigMapper.updateById(existing);
        }
        return dto;
    }

    public ProductQuotaConfigDTO updateStatus(String productCode, String status) {
        ProductQuotaConfigDTO current = getByCode(productCode);
        if (current == null) {
            throw new BusinessException("产品额度配置不存在: " + productCode);
        }
        current.setStatus("INACTIVE".equalsIgnoreCase(status) ? "INACTIVE" : "ACTIVE");
        return saveOrUpdate(current, false);
    }

    public void deleteByCode(String productCode) {
        SysParamConfig existing = sysParamConfigMapper.selectByCode(paramCodeKey(productCode));
        if (existing == null) {
            throw new BusinessException("产品配置未持久化或不存在，默认内置产品可通过停用替代删除");
        }
        sysParamConfigMapper.deleteById(existing.getParamId());
    }

    private List<ProductQuotaConfigDTO> loadAllMerged() {
        Map<String, ProductQuotaConfigDTO> map = new LinkedHashMap<>();
        for (ProductQuotaConfigDTO def : defaultCatalog()) {
            map.put(def.getProductCode(), def);
        }
        List<SysParamConfig> params = sysParamConfigMapper.selectAll();
        if (params != null) {
            for (SysParamConfig p : params) {
                if (PARAM_GROUP.equals(p.getParamGroup()) && p.getParamValue() != null) {
                    try {
                        ProductQuotaConfigDTO parsed = objectMapper.readValue(p.getParamValue(), ProductQuotaConfigDTO.class);
                        if (parsed.getProductCode() != null) {
                            map.put(parsed.getProductCode(), parsed);
                        }
                    } catch (Exception e) {
                        log.warn("Failed to parse product quota config paramCode={}", p.getParamCode(), e);
                    }
                }
            }
        }
        List<ProductQuotaConfigDTO> list = new ArrayList<>(map.values());
        list.sort(Comparator.comparing(p -> p.getSortOrder() != null ? p.getSortOrder() : 999));
        return list;
    }

    private String paramCodeKey(String productCode) {
        return "PQ_" + productCode.trim().toUpperCase();
    }

    private List<ProductQuotaConfigDTO> defaultCatalog() {
        List<ProductQuotaConfigDTO> list = new ArrayList<>();
        list.add(buildDefault("CREDIT_LINE", "综合授信", "COMPREHENSIVE", true,
                List.of("GROUP", "CUSTOMER"), 12, new BigDecimal("1.00"), true, false, 1,
                "集团或单一客户最高综合授信额度，可拆分子产品限额"));
        list.add(buildDefault("WORKING_CAPITAL", "流动资金贷款", "LOAN", true,
                List.of("CUSTOMER", "PRODUCT"), 12, new BigDecimal("0.50"), true, false, 2,
                "用于企业日常生产经营周转，支持循环支用，单笔不超过该额度50%"));
        list.add(buildDefault("TRADE_FINANCE", "贸易融资", "TRADE", true,
                List.of("CUSTOMER", "PRODUCT"), 6, new BigDecimal("0.60"), true, true, 3,
                "信用证、押汇、保理等贸易融资业务，需核验贸易背景与担保"));
        list.add(buildDefault("GUARANTEE_QUOTA", "担保额度", "GUARANTEE", true,
                List.of("GROUP", "CUSTOMER", "PRODUCT"), 24, new BigDecimal("0.40"), true, true, 4,
                "保函、备用信用证等表外担保承诺类额度，单笔不超过40%"));
        list.add(buildDefault("FIXED_ASSET_LOAN", "固定资产贷款", "LOAN", false,
                List.of("CUSTOMER", "PRODUCT"), 36, new BigDecimal("1.00"), true, true, 5,
                "中长期项目及固定资产投资贷款，非循环额度，需落实抵质押"));
        list.add(buildDefault("BANK_ACCEPTANCE", "银行承兑汇票", "TRADE", true,
                List.of("CUSTOMER", "PRODUCT"), 6, new BigDecimal("0.50"), true, true, 6,
                "银票承兑敞口额度，支持循环使用，需缴纳保证金或授信覆盖"));
        return list;
    }

    private ProductQuotaConfigDTO buildDefault(String code, String name, String category, boolean revolving,
                                             List<String> levels, int termMonths, BigDecimal maxSingleRatio,
                                             boolean allowPreOccupy, boolean guaranteeRequired, int sortOrder, String desc) {
        ProductQuotaConfigDTO dto = new ProductQuotaConfigDTO();
        dto.setProductCode(code);
        dto.setProductName(name);
        dto.setCategory(category);
        dto.setRevolving(revolving);
        dto.setApplicableLevels(levels);
        dto.setDefaultTermMonths(termMonths);
        dto.setMaxSingleRatio(maxSingleRatio);
        dto.setAllowPreOccupy(allowPreOccupy);
        dto.setGuaranteeRequired(guaranteeRequired);
        dto.setStatus("ACTIVE");
        dto.setSortOrder(sortOrder);
        dto.setDescription(desc);
        return dto;
    }
}
