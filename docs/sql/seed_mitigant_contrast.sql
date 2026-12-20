-- =====================================================================
-- 阶段 B1-4 缓释对照样本种子脚本（独立执行，不放入 db/migrations/）
-- 目标：幂等、零漂移写入 2 笔 data_realm='STORY' 对照样本（不含生成列 available_quota，无 DEMO_/SIM_ 前缀）
--   1. CUST_CONTRAST_MARGIN  : 限额 5,000万 / 名义占用 3,500万 / 特定化现金保证金缓释 1,500万 / 敞口占用 2,000万
--   2. CUST_CONTRAST_MORTGAGE: 限额 5,000万 / 名义占用 3,500万 / 商业房产抵押仅备注、缓释 0 / 敞口占用 3,500万
-- =====================================================================

-- 1) 样本一：特定化现金保证金缓释对照（敞口 = 名义 - 缓释 = 2,000万）
INSERT INTO t_credit_quota (
    customer_id,
    quota_type,
    quota_subtype,
    total_quota,
    used_quota,
    frozen_quota,
    currency,
    quota_level,
    effective_date,
    expire_date,
    quota_status,
    data_realm,
    guarantee_info,
    risk_control_measures,
    quota_manager,
    created_by,
    updated_by,
    node_code,
    product_code,
    risk_category,
    revolving_type,
    mitigant_mode,
    exposure_limit_amt,
    ccf_rate,
    min_margin_ratio,
    margin_check_scope,
    pre_occupied_nominal,
    confirmed_nominal,
    nominal_occupied,
    mitigant_deducted,
    excess_mitigant_amt,
    pre_occupied_exposure,
    confirmed_exposure,
    exposure_occupied,
    over_limit_amt,
    nominal_over_limit_amt,
    available_exposure,
    cumulative_drawn_nominal,
    cumulative_drawn_exposure,
    pool_mitigant_net_cny,
    version
) VALUES (
    'CUST_CONTRAST_MARGIN',
    'WORKING_CAPITAL',
    'GENERAL_LOAN',
    50000000.00,
    35000000.00,
    0.00,
    'CNY',
    'PRODUCT',
    '2026-01-01',
    '2027-12-31',
    'ACTIVE',
    'STORY',
    '特定化现金保证金 1,500 万元（低风险缓释，可抵扣敞口）',
    '逐笔绑定保证金台账 MIT_CONTRAST_CASH_01，实时核验敞口公式',
    'SYSTEM',
    'SEED_B1_4',
    'SEED_B1_4',
    'NODE_CONTRAST_MARGIN',
    'WC_LOAN',
    'GENERAL',
    'REVOLVING',
    'DEAL_SPECIFIC',
    50000000.00,
    1.000000,
    0.000000,
    'SINGLE',
    0.00,
    35000000.00,
    35000000.00,
    15000000.00,
    0.00,
    0.00,
    20000000.00,
    20000000.00,
    0.00,
    0.00,
    30000000.00,
    35000000.00,
    20000000.00,
    0.00,
    0
)
ON DUPLICATE KEY UPDATE
    total_quota = VALUES(total_quota),
    used_quota = VALUES(used_quota),
    exposure_limit_amt = VALUES(exposure_limit_amt),
    confirmed_nominal = VALUES(confirmed_nominal),
    nominal_occupied = VALUES(nominal_occupied),
    mitigant_deducted = VALUES(mitigant_deducted),
    confirmed_exposure = VALUES(confirmed_exposure),
    exposure_occupied = VALUES(exposure_occupied),
    available_exposure = VALUES(available_exposure),
    data_realm = 'STORY',
    mitigant_mode = 'DEAL_SPECIFIC',
    updated_by = 'SEED_B1_4';

-- 2) 样本二：商业房产抵押仅备注对照（缓释 = 0，敞口 = 名义 = 3,500万）
INSERT INTO t_credit_quota (
    customer_id,
    quota_type,
    quota_subtype,
    total_quota,
    used_quota,
    frozen_quota,
    currency,
    quota_level,
    effective_date,
    expire_date,
    quota_status,
    data_realm,
    guarantee_info,
    risk_control_measures,
    quota_manager,
    created_by,
    updated_by,
    node_code,
    product_code,
    risk_category,
    revolving_type,
    mitigant_mode,
    exposure_limit_amt,
    ccf_rate,
    min_margin_ratio,
    margin_check_scope,
    pre_occupied_nominal,
    confirmed_nominal,
    nominal_occupied,
    mitigant_deducted,
    excess_mitigant_amt,
    pre_occupied_exposure,
    confirmed_exposure,
    exposure_occupied,
    over_limit_amt,
    nominal_over_limit_amt,
    available_exposure,
    cumulative_drawn_nominal,
    cumulative_drawn_exposure,
    pool_mitigant_net_cny,
    version
) VALUES (
    'CUST_CONTRAST_MORTGAGE',
    'WORKING_CAPITAL',
    'GENERAL_LOAN',
    50000000.00,
    35000000.00,
    0.00,
    'CNY',
    'PRODUCT',
    '2026-01-01',
    '2027-12-31',
    'ACTIVE',
    'STORY',
    '商业房产抵押（备注，不抵扣敞口，仅作一般抵押/CP门禁留痕）',
    '一般抵押不计入低风险缓释，敞口按名义全额 3,500 万元计量',
    'SYSTEM',
    'SEED_B1_4',
    'SEED_B1_4',
    'NODE_CONTRAST_MORTGAGE',
    'WC_LOAN',
    'GENERAL',
    'REVOLVING',
    'NONE',
    50000000.00,
    1.000000,
    0.000000,
    'SINGLE',
    0.00,
    35000000.00,
    35000000.00,
    0.00,
    0.00,
    0.00,
    35000000.00,
    35000000.00,
    0.00,
    0.00,
    15000000.00,
    35000000.00,
    35000000.00,
    0.00,
    0
)
ON DUPLICATE KEY UPDATE
    total_quota = VALUES(total_quota),
    used_quota = VALUES(used_quota),
    exposure_limit_amt = VALUES(exposure_limit_amt),
    confirmed_nominal = VALUES(confirmed_nominal),
    nominal_occupied = VALUES(nominal_occupied),
    mitigant_deducted = VALUES(mitigant_deducted),
    confirmed_exposure = VALUES(confirmed_exposure),
    exposure_occupied = VALUES(exposure_occupied),
    available_exposure = VALUES(available_exposure),
    data_realm = 'STORY',
    mitigant_mode = 'NONE',
    updated_by = 'SEED_B1_4';

-- 3) 绑定缓释品台账 MIT_CONTRAST_CASH_01（幂等）
SET @margin_quota_id := (
    SELECT quota_id FROM t_credit_quota WHERE node_code = 'NODE_CONTRAST_MARGIN' LIMIT 1
);

INSERT INTO t_mitigant_ledger (
    mitigant_no,
    customer_id,
    quota_id,
    mitigant_type,
    pool_mode,
    orig_currency,
    orig_face_amt,
    haircut_rate,
    fx_rate,
    net_cny_amt,
    allocated_cny_amt,
    available_cny_amt,
    maturity_date,
    valuation_date,
    mitigant_status,
    external_ref_no,
    remark,
    version,
    created_by,
    updated_by
) VALUES (
    'MIT_CONTRAST_CASH_01',
    'CUST_CONTRAST_MARGIN',
    @margin_quota_id,
    'CASH_MARGIN',
    'DEAL_SPECIFIC',
    'CNY',
    15000000.00,
    0.000000,
    1.000000,
    15000000.00,
    15000000.00,
    0.00,
    '2027-12-31',
    '2026-12-20',
    'VALID',
    'EXT_MARGIN_CONTRAST_01',
    '特定化现金保证金对照样本（阶段 B1-4）',
    0,
    'SEED_B1_4',
    'SEED_B1_4'
)
ON DUPLICATE KEY UPDATE
    quota_id = @margin_quota_id,
    orig_face_amt = 15000000.00,
    net_cny_amt = 15000000.00,
    allocated_cny_amt = 15000000.00,
    available_cny_amt = 0.00,
    mitigant_status = 'VALID',
    updated_by = 'SEED_B1_4';

-- 4) 绑定缓释分配明细（幂等，避免重复插入）
SET @mitigant_id := (
    SELECT mitigant_id FROM t_mitigant_ledger WHERE mitigant_no = 'MIT_CONTRAST_CASH_01' LIMIT 1
);

INSERT INTO t_mitigant_allocation (
    mitigant_id,
    quota_id,
    occupancy_id,
    allocated_cny_amt,
    released_cny_amt,
    allocation_status,
    remark,
    created_by,
    updated_by
)
SELECT
    @mitigant_id,
    @margin_quota_id,
    NULL,
    15000000.00,
    0.00,
    'ACTIVE',
    '特定化现金保证金分配对照（阶段 B1-4）',
    'SEED_B1_4',
    'SEED_B1_4'
FROM DUAL
WHERE @mitigant_id IS NOT NULL
  AND @margin_quota_id IS NOT NULL
  AND NOT EXISTS (
      SELECT 1 FROM t_mitigant_allocation
      WHERE mitigant_id = @mitigant_id
        AND quota_id = @margin_quota_id
        AND allocation_status = 'ACTIVE'
  );

-- =====================================================================
-- 只读验收 SQL（共 3 条，执行后核对结果）
-- =====================================================================

-- 验收 1：2 条对照样本四元公式零误差（期望 diff_formula = 0.00）
SELECT
    customer_id,
    node_code,
    data_realm,
    total_quota,
    nominal_occupied,
    mitigant_deducted,
    exposure_occupied,
    (nominal_occupied - mitigant_deducted - exposure_occupied) AS diff_formula,
    available_exposure
FROM t_credit_quota
WHERE node_code IN ('NODE_CONTRAST_MARGIN', 'NODE_CONTRAST_MORTGAGE')
ORDER BY node_code;

-- 验收 2：缓释台账与分配明细合计均为 15,000,000.00
SELECT
    m.mitigant_no,
    m.net_cny_amt AS ledger_net_cny,
    m.allocated_cny_amt AS ledger_allocated_cny,
    COALESCE(SUM(a.allocated_cny_amt - a.released_cny_amt), 0.00) AS alloc_active_sum
FROM t_mitigant_ledger m
LEFT JOIN t_mitigant_allocation a
  ON a.mitigant_id = m.mitigant_id AND a.allocation_status = 'ACTIVE'
WHERE m.mitigant_no = 'MIT_CONTRAST_CASH_01'
GROUP BY m.mitigant_no, m.net_cny_amt, m.allocated_cny_amt;

-- 验收 3：排除 2 条对照样本后的存量零漂移基线核对
SELECT
    COUNT(*) AS existing_story_rows,
    COALESCE(SUM(total_quota), 0.00) AS sum_total_quota,
    COALESCE(SUM(used_quota), 0.00) AS sum_used_quota,
    COALESCE(SUM(exposure_occupied), 0.00) AS sum_exposure_occupied,
    COALESCE(SUM(mitigant_deducted), 0.00) AS sum_mitigant_deducted
FROM t_credit_quota
WHERE data_realm = 'STORY'
  AND (node_code IS NULL OR node_code NOT IN ('NODE_CONTRAST_MARGIN', 'NODE_CONTRAST_MORTGAGE'));
