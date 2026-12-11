package com.bank.creditquota.dto;

import com.bank.creditquota.entity.CreditQuota;
import lombok.Data;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 额度多层管控视图 DTO：包含当前额度、自顶向下的祖先链、完整层级树及汇总指标
 */
@Data
public class QuotaHierarchyDTO {
    private CreditQuota currentQuota;
    private String allocationMode;
    private List<CreditQuota> ancestors = new ArrayList<>();
    private QuotaHierarchyNodeDTO tree;
    private BigDecimal totalChildQuota = BigDecimal.ZERO;
    private int activeChildCount;
}
