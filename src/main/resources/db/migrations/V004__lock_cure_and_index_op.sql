-- =============================================================================
-- V004__lock_cure_and_index_op.sql
-- 阶段 A · A-1: 节点锁增加宽限期截止日 cure_deadline + 风险指标增加比较方向 compare_op
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 前置条件: 已执行 V001__p0_schema.sql、V002__backfill_quota_defaults.sql、V003__quota_data_realm.sql
-- 约束:
--   1. spring.sql.init.mode 与 spring.flyway.enabled 保持关闭，由运维/Railway 控制台显式执行本脚本
--   2. 严禁执行 src/main/resources/db/migration_to_optimized_schema.sql
--   3. compare_op 定义触发超限/预警的比较方向：
--        GT: index_value > threshold_value 视为超限（默认，如资产负债率/担保集中度/额度使用率）
--        LT: index_value < threshold_value 视为超限（如信用评分/现金流覆盖率/净利润增长率）
-- =============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v004_add_column_if_not_exists $$
CREATE PROCEDURE _v004_add_column_if_not_exists(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64),
    IN p_definition TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND COLUMN_NAME = p_column
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD COLUMN `', p_column, '` ', p_definition);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DROP PROCEDURE IF EXISTS _v004_add_index_if_not_exists $$
CREATE PROCEDURE _v004_add_index_if_not_exists(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64),
    IN p_cols VARCHAR(255)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND INDEX_NAME = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD INDEX `', p_index, '` (', p_cols, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DELIMITER ;

-- =============================================================================
-- 一、t_credit_node_lock 新增宽限期截止日 cure_deadline 及扫描索引
-- =============================================================================
CALL _v004_add_column_if_not_exists(
    't_credit_node_lock',
    'cure_deadline',
    'DATE NULL COMMENT ''宽限期截止日(如FX_REVAL_BREACH超额T+5工作日，超期升级硬锁)'' AFTER `lock_status`'
);

CALL _v004_add_index_if_not_exists(
    't_credit_node_lock',
    'idx_node_lock_cure_deadline',
    '`lock_status`, `cure_deadline`'
);

-- =============================================================================
-- 二、t_risk_monitoring_index 新增 compare_op 并按指标含义幂等回填 GT / LT
-- =============================================================================
CALL _v004_add_column_if_not_exists(
    't_risk_monitoring_index',
    'compare_op',
    'VARCHAR(8) NOT NULL DEFAULT ''GT'' COMMENT ''触发超限/预警的比较方向(GT:指标值>阈值, LT:指标值<阈值)'' AFTER `threshold_value`'
);

-- 2.1 兜底清理空值/非法值为 GT
UPDATE t_risk_monitoring_index
SET compare_op = 'GT'
WHERE compare_op IS NULL
   OR compare_op = ''
   OR compare_op NOT IN ('GT', 'LT');

-- 2.2 按指标含义回填 LT（数值越低越差/低于阈值触发预警的指标）
--     覆盖 schema.sql 预置种子：CREDIT_SCORE(内部信用评分)、CASH_FLOW_RATIO(经营现金流覆盖率)、NET_PROFIT_GROWTH(净利润增长率)
--     及常见同类偿债/盈利指标编码与名称模式
UPDATE t_risk_monitoring_index
SET compare_op = 'LT'
WHERE compare_op <> 'LT'
  AND (
      index_code IN (
          'CREDIT_SCORE',
          'CASH_FLOW_RATIO',
          'NET_PROFIT_GROWTH',
          'CURRENT_RATIO',
          'QUICK_RATIO',
          'INTEREST_COVERAGE',
          'COVERAGE_RATIO',
          'PROFIT_MARGIN',
          'GROSS_MARGIN',
          'ROE',
          'ROA'
      )
      OR index_name LIKE '%评分%'
      OR index_name LIKE '%覆盖率%'
      OR index_name LIKE '%增长率%'
      OR index_name LIKE '%流动比率%'
      OR index_name LIKE '%速动比率%'
      OR index_name LIKE '%保障倍数%'
      OR index_name LIKE '%净利率%'
  );

-- 2.3 显式确认 GT（数值越高越差/高于阈值触发预警的指标，防止误标）
UPDATE t_risk_monitoring_index
SET compare_op = 'GT'
WHERE compare_op <> 'GT'
  AND index_code IN (
      'DEBT_RATIO',
      'GUARANTEE_RATIO',
      'QUOTA_USAGE_RATE'
  );

-- 清理临时辅助存储过程
DROP PROCEDURE IF EXISTS _v004_add_column_if_not_exists;
DROP PROCEDURE IF EXISTS _v004_add_index_if_not_exists;

-- =============================================================================
-- 三、只读校验 SQL
-- =============================================================================
SELECT
    index_code,
    index_name,
    compare_op,
    COUNT(*) AS row_cnt
FROM t_risk_monitoring_index
GROUP BY index_code, index_name, compare_op
ORDER BY compare_op, index_code;

SELECT
    COUNT(*) AS lock_total_cnt,
    SUM(CASE WHEN cure_deadline IS NOT NULL THEN 1 ELSE 0 END) AS with_cure_deadline_cnt
FROM t_credit_node_lock;
