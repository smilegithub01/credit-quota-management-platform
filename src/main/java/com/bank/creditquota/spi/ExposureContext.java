package com.bank.creditquota.spi;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 单笔额度预检或占用的统一维度上下文。
 * 通过强类型核心字段与可扩展 dimensionTags 支撑积木式管控规则插件。
 */
public class ExposureContext {

    private Long quotaId;
    private String customerId;
    private String groupId;
    private String approvalId;
    private String origCurrency;
    private BigDecimal origAmt;
    private BigDecimal fxRate;
    private BigDecimal cnyNominalAmt;
    private String countryCode;
    private String industryCode;
    private Boolean relatedParty;
    private Map<String, Object> dimensionTags = new LinkedHashMap<>();

    public Long getQuotaId() {
        return quotaId;
    }

    public ExposureContext setQuotaId(Long quotaId) {
        this.quotaId = quotaId;
        return this;
    }

    public String getCustomerId() {
        return customerId;
    }

    public ExposureContext setCustomerId(String customerId) {
        this.customerId = customerId;
        return this;
    }

    public String getGroupId() {
        return groupId;
    }

    public ExposureContext setGroupId(String groupId) {
        this.groupId = groupId;
        return this;
    }

    public String getApprovalId() {
        return approvalId;
    }

    public ExposureContext setApprovalId(String approvalId) {
        this.approvalId = approvalId;
        return this;
    }

    public String getOrigCurrency() {
        return origCurrency;
    }

    public ExposureContext setOrigCurrency(String origCurrency) {
        this.origCurrency = origCurrency;
        return this;
    }

    public BigDecimal getOrigAmt() {
        return origAmt;
    }

    public ExposureContext setOrigAmt(BigDecimal origAmt) {
        this.origAmt = origAmt;
        return this;
    }

    public BigDecimal getFxRate() {
        return fxRate;
    }

    public ExposureContext setFxRate(BigDecimal fxRate) {
        this.fxRate = fxRate;
        return this;
    }

    public BigDecimal getCnyNominalAmt() {
        return cnyNominalAmt;
    }

    public ExposureContext setCnyNominalAmt(BigDecimal cnyNominalAmt) {
        this.cnyNominalAmt = cnyNominalAmt;
        return this;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public ExposureContext setCountryCode(String countryCode) {
        this.countryCode = countryCode;
        return this;
    }

    public String getIndustryCode() {
        return industryCode;
    }

    public ExposureContext setIndustryCode(String industryCode) {
        this.industryCode = industryCode;
        return this;
    }

    public Boolean getRelatedParty() {
        return relatedParty;
    }

    public ExposureContext setRelatedParty(Boolean relatedParty) {
        this.relatedParty = relatedParty;
        return this;
    }

    public Map<String, Object> getDimensionTags() {
        return Collections.unmodifiableMap(dimensionTags);
    }

    public ExposureContext setDimensionTags(Map<String, Object> dimensionTags) {
        this.dimensionTags = new LinkedHashMap<>();
        if (dimensionTags != null) {
            dimensionTags.forEach((key, value) -> {
                if (key != null) {
                    this.dimensionTags.put(key, value);
                }
            });
        }
        return this;
    }

    public ExposureContext putTag(String key, Object value) {
        if (key != null) {
            this.dimensionTags.put(key, value);
        }
        return this;
    }

    public Object getTag(String key) {
        if (key == null) {
            return null;
        }
        return this.dimensionTags.get(key);
    }

    public <T> T getTag(String key, Class<T> type) {
        Object value = getTag(key);
        if (value == null || type == null || !type.isInstance(value)) {
            return null;
        }
        return type.cast(value);
    }

    public Object removeTag(String key) {
        if (key == null) {
            return null;
        }
        return this.dimensionTags.remove(key);
    }
}
