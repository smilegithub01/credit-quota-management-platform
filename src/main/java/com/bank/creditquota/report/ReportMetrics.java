package com.bank.creditquota.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 报表指标口径的单一实现。
 *
 * <p>所有报表（客户 / 批复 / 限额三个维度）共用本类计算指标，前端不做指标计算，
 * 避免"同一个占用率在两张报表里算出两个数"。新增报表时先在此处补口径。</p>
 *
 * <p>口径定义（与《额度管控与报表视图系统方案》3.4 节一致）：
 * <ul>
 *   <li>总额度 = SUM(total_quota)</li>
 *   <li>已用额度 = SUM(used_quota)</li>
 *   <li>可用额度 = SUM(available_quota)（生成列，恒等于 总额度 - 已用）</li>
 *   <li>占用率 = 已用 / 总额度 × 100%</li>
 *   <li>超限 = 占用率 &gt; 100%，或 可用额度 &lt; 0</li>
 * </ul>
 */
public final class ReportMetrics {

    private ReportMetrics() {
    }

    // ==================== 交易类型（t_quota_usage_detail.transaction_type） ====================
    /** 占用：真实扣减已用额度 */
    public static final String TX_OCCUPY = "OCCUPY";
    /** 释放：还款/解约后归还额度 */
    public static final String TX_RELEASE = "RELEASE";
    /** 预占：只动冻结额度，不增加已用 */
    public static final String TX_PRE_OCCUPY = "PRE_OCCUPY";
    /** 撤销预占 */
    public static final String TX_CANCEL_PRE_OCCUPY = "CANCEL_PRE_OCCUPY";
    public static final String TX_FREEZE = "FREEZE";
    public static final String TX_UNFREEZE = "UNFREEZE";
    public static final String TX_ADJUST = "ADJUST";

    // ==================== 演示数据标记 ====================
    /** 演示数据在 created_by 上打标，重置时按此标记精确回滚 */
    public static final String DEMO_CREATED_BY = "DEMO";

    // ==================== 业务系统字典 ====================
    /** 业务系统编码 → 中文名。报表展示与模拟器共用同一份字典，避免前后端各写一套 */
    public static final Map<String, String> BUSINESS_SYSTEM_LABELS;

    /** 业务系统编码 → 默认业务类型 */
    public static final Map<String, String> BUSINESS_SYSTEM_DEFAULT_TYPE;

    static {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("LOAN_SYS", "信贷管理系统");
        labels.put("CARD_SYS", "信用卡中心");
        labels.put("TRADE_SYS", "贸易融资系统");
        labels.put("GUARANTEE_SYS", "担保业务系统");
        labels.put("CORE_SYS", "核心账务系统");
        BUSINESS_SYSTEM_LABELS = Map.copyOf(labels);

        Map<String, String> types = new LinkedHashMap<>();
        types.put("LOAN_SYS", "LOAN");
        types.put("CARD_SYS", "ACCEPTANCE");
        types.put("TRADE_SYS", "TRADE_FINANCE");
        types.put("GUARANTEE_SYS", "GUARANTEE");
        types.put("CORE_SYS", "WORKING_CAPITAL");
        BUSINESS_SYSTEM_DEFAULT_TYPE = Map.copyOf(types);
    }

    public static List<String> demoBusinessSystems() {
        return List.copyOf(BUSINESS_SYSTEM_LABELS.keySet());
    }

    public static String labelOfBusinessSystem(String code) {
        if (code == null || code.isBlank()) {
            return "手工操作";
        }
        return BUSINESS_SYSTEM_LABELS.getOrDefault(code, code);
    }

    // ==================== 指标计算 ====================

    /**
     * 占用率（返回百分数，如 32.50 表示 32.50%）。
     * 总额度为 0 或 null 时返回 0，避免除零。
     */
    public static BigDecimal usageRate(BigDecimal used, BigDecimal total) {
        if (used == null || total == null || total.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return used.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP);
    }

    /** 占比：part / whole × 100，whole 为 0 时返回 0 */
    public static BigDecimal ratio(BigDecimal part, BigDecimal whole) {
        return usageRate(part, whole);
    }

    /** 是否超限：占用率 > 100% 或可用额度为负 */
    public static boolean isOverLimit(BigDecimal used, BigDecimal total) {
        if (used == null || total == null) {
            return false;
        }
        if (total.signum() > 0 && used.compareTo(total) > 0) {
            return true;
        }
        return total.signum() > 0 && total.subtract(used).signum() < 0;
    }

    /** 是否接近上限（占用率达到阈值的 90% 视为临界，阈值默认 80%） */
    public static boolean isNearLimit(BigDecimal ratePercent, BigDecimal thresholdPercent) {
        if (ratePercent == null || thresholdPercent == null) {
            return false;
        }
        BigDecimal near = thresholdPercent.multiply(BigDecimal.valueOf(0.9));
        return ratePercent.compareTo(near) >= 0 && ratePercent.compareTo(BigDecimal.valueOf(100)) <= 0;
    }

    /** 安全相加，null 视为 0 */
    public static BigDecimal add(BigDecimal a, BigDecimal b) {
        return (a == null ? BigDecimal.ZERO : a).add(b == null ? BigDecimal.ZERO : b);
    }

    /** 安全相减，null 视为 0 */
    public static BigDecimal subtract(BigDecimal a, BigDecimal b) {
        return (a == null ? BigDecimal.ZERO : a).subtract(b == null ? BigDecimal.ZERO : b);
    }

    /** 元转万元，保留 2 位 */
    public static BigDecimal toWan(BigDecimal amount) {
        if (amount == null) {
            return BigDecimal.ZERO;
        }
        return amount.divide(BigDecimal.valueOf(10000), 2, RoundingMode.HALF_UP);
    }
}
