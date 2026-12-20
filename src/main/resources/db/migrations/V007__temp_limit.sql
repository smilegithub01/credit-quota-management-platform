-- ============================================================================
-- V007: 临时额度 (Temp Limit) DDL 迁移
-- 目标表: t_credit_quota
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: 通过 information_schema 检查列/索引是否存在后动态执行，可安全重复执行
-- 执行策略: 遵循“先库后码”原则，确认 V006 已执行并完成备份后再执行本脚本
-- ============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v007_add_column_if_not_exists$$
CREATE PROCEDURE _v007_add_column_if_not_exists(
    IN p_table_name VARCHAR(64),
    IN p_column_name VARCHAR(64),
    IN p_column_def TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table_name
          AND COLUMN_NAME = p_column_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD COLUMN `', p_column_name, '` ', p_column_def);
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DROP PROCEDURE IF EXISTS _v007_add_index_if_not_exists$$
CREATE PROCEDURE _v007_add_index_if_not_exists(
    IN p_table_name VARCHAR(64),
    IN p_index_name VARCHAR(64),
    IN p_index_cols VARCHAR(255)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table_name
          AND INDEX_NAME = p_index_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD INDEX `', p_index_name, '` (', p_index_cols, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

-- 1. t_credit_quota 幂等新增临时额度字段
CALL _v007_add_column_if_not_exists(
    't_credit_quota',
    'temp_limit_amt',
    "DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '临时额度金额(元)'"
)$$

CALL _v007_add_column_if_not_exists(
    't_credit_quota',
    'temp_expire_date',
    "DATE NULL COMMENT '临时额度到期日'"
)$$

CALL _v007_add_column_if_not_exists(
    't_credit_quota',
    'temp_status',
    "VARCHAR(16) NOT NULL DEFAULT 'NONE' COMMENT '临时额度状态(NONE/ACTIVE/EXPIRED/CANCELLED)'"
)$$

-- 2. t_credit_quota 幂等新增临时额度到期巡检索引
CALL _v007_add_index_if_not_exists(
    't_credit_quota',
    'idx_quota_temp_expire',
    '`temp_status`, `temp_expire_date`'
)$$

-- 3. 清理临时存储过程
DROP PROCEDURE IF EXISTS _v007_add_column_if_not_exists$$
DROP PROCEDURE IF EXISTS _v007_add_index_if_not_exists$$

DELIMITER ;

-- ============================================================================
-- 4. 存量默认值回填（幂等兜底）
-- ============================================================================
UPDATE t_credit_quota
SET temp_limit_amt = 0.00
WHERE temp_limit_amt IS NULL;

UPDATE t_credit_quota
SET temp_status = 'NONE'
WHERE temp_status IS NULL OR TRIM(temp_status) = '';

-- ============================================================================
-- 5. 只读校验 SQL（执行后核对输出）
-- ============================================================================
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_credit_quota'
  AND COLUMN_NAME IN ('temp_limit_amt', 'temp_expire_date', 'temp_status')
ORDER BY ORDINAL_POSITION;

SELECT INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') AS index_columns
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_credit_quota'
  AND INDEX_NAME = 'idx_quota_temp_expire'
GROUP BY INDEX_NAME;

SELECT
    COUNT(*) AS total_rows,
    SUM(CASE WHEN temp_status = 'NONE' THEN 1 ELSE 0 END) AS status_none_cnt,
    SUM(CASE WHEN temp_status NOT IN ('NONE', 'ACTIVE', 'EXPIRED', 'CANCELLED') THEN 1 ELSE 0 END) AS invalid_status_cnt,
    SUM(CASE WHEN temp_limit_amt < 0 THEN 1 ELSE 0 END) AS negative_amt_cnt
FROM t_credit_quota;
