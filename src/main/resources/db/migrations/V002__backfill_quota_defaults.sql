-- =============================================================================
-- V002__backfill_quota_defaults.sql
-- Batch 1 · PR-8: 存量 t_credit_quota 四元账本默认列幂等回填脚本
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 前置条件: 已执行 V001__p0_schema.sql（先库后码，幂等可重复执行）
-- 约束:
--   1. spring.sql.init.mode 保持 never，由运维/Railway 控制台显式执行本脚本
--   2. 严禁执行 src/main/resources/db/migration_to_optimized_schema.sql
--   3. 金额统一单位为「元」，统一精度 DECIMAL(20,2)
--   4. 本脚本仅回填存量空值/初始占位值，重复执行不会覆盖已产生的业务变更
--   5. 回填后大盘 9.89 亿总额 / 2.56 亿已用口径应保持 0 偏差
-- =============================================================================

-- 1. 回填四元账本金额默认列（仅针对尚未回填 exposure_limit_amt 的存量行，确保严格幂等）
UPDATE t_credit_quota
SET
    exposure_limit_amt        = COALESCE(total_quota, 0.00),
    nominal_occupied          = COALESCE(used_quota, 0.00),
    confirmed_nominal         = COALESCE(used_quota, 0.00),
    exposure_occupied         = COALESCE(used_quota, 0.00),
    confirmed_exposure        = COALESCE(used_quota, 0.00),
    available_exposure        = GREATEST(COALESCE(total_quota, 0.00) - COALESCE(used_quota, 0.00), 0.00),
    cumulative_drawn_nominal  = COALESCE(used_quota, 0.00),
    cumulative_drawn_exposure = COALESCE(used_quota, 0.00)
WHERE exposure_limit_amt IS NULL;

-- 2. 回填循环属性默认值（仅补齐空值，不覆盖已标记的 NON_REVOLVING）
UPDATE t_credit_quota
SET revolving_type = 'REVOLVING'
WHERE revolving_type IS NULL OR revolving_type = '';

-- 3. 回填缓释模式默认值（兼容 V001 初始占位值 NONE，不覆盖已标记的 POOL_NETTING / PER_CONTRACT）
UPDATE t_credit_quota
SET mitigant_mode = 'PER_CONTRACT'
WHERE mitigant_mode IS NULL OR mitigant_mode = '' OR mitigant_mode = 'NONE';

-- 4. 回填风险分类默认值（仅补齐空值，不覆盖已标记的 LOW_RISK / MIXED）
UPDATE t_credit_quota
SET risk_category = 'EXPOSURE'
WHERE risk_category IS NULL OR risk_category = '';

-- 5. 回填乐观锁版本号默认值
UPDATE t_credit_quota
SET version = COALESCE(version, 0)
WHERE version IS NULL;

-- =============================================================================
-- 6. 回填后只读对账校验 SQL（确认 0 偏差，可直接在 Railway MySQL 客户端查看结果）
-- =============================================================================
SELECT
    COUNT(*)                                                              AS total_rows,
    SUM(COALESCE(total_quota, 0.00))                                      AS sum_total_quota,
    SUM(COALESCE(exposure_limit_amt, 0.00))                               AS sum_exposure_limit_amt,
    SUM(COALESCE(total_quota, 0.00) - COALESCE(exposure_limit_amt, 0.00)) AS diff_limit,
    SUM(COALESCE(used_quota, 0.00))                                       AS sum_used_quota,
    SUM(COALESCE(nominal_occupied, 0.00))                                 AS sum_nominal_occupied,
    SUM(COALESCE(confirmed_nominal, 0.00))                                AS sum_confirmed_nominal,
    SUM(COALESCE(exposure_occupied, 0.00))                                AS sum_exposure_occupied,
    SUM(COALESCE(used_quota, 0.00) - COALESCE(exposure_occupied, 0.00))   AS diff_occupied,
    SUM(COALESCE(available_exposure, 0.00))                               AS sum_available_exposure
FROM t_credit_quota;
