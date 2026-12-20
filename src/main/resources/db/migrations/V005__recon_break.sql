-- ============================================================================
-- V005: 日终对账差异池 (Recon Break) DDL 迁移
-- 目标表: t_recon_break
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: CREATE TABLE IF NOT EXISTS + information_schema 动态补列/补索引，可安全重复执行
--
-- 与实库类型对齐说明:
--   1. quota_id 对齐 t_credit_quota.quota_id (BIGINT)，可为空以容纳“核心有账但本地无匹配节点”的差异记录。
--   2. business_ref_no 对齐 t_credit_occupancy.business_ref_no (VARCHAR(100))。
--   3. resolved_action_id 对齐 t_approval_action.action_id (BIGINT)。
--   4. 说明：本脚本版本号为 V005（早于已合入的 V006/V007/V008），若后续启用 Flyway
--      且目标库已执行 V006-V008，须先手工执行本脚本再设置基线，或开启 out-of-order=true。
-- ============================================================================

-- 1. 幂等建表（空库或未建表环境）
CREATE TABLE IF NOT EXISTS t_recon_break (
    break_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '差异记录ID',
    file_date DATE NOT NULL COMMENT '对账文件营业日期',
    batch_no VARCHAR(64) NOT NULL COMMENT '对账批次号',
    quota_id BIGINT NULL COMMENT '关联额度节点ID(对齐 t_credit_quota.quota_id)',
    business_ref_no VARCHAR(100) NOT NULL COMMENT '业务参考号(对齐 t_credit_occupancy.business_ref_no)',
    system_confirmed_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '本系统实占已确认金额(元)',
    core_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '核心系统账面金额(元)',
    diff_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '差异金额(元，core_amt - system_confirmed_amt)',
    excluded_pre_occupied_amt DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '剔除未入账预占金额(元)',
    break_status VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '差异状态(OPEN/RESOLVED/IGNORED)',
    resolved_by VARCHAR(64) NULL COMMENT '处置/复核人账号',
    resolved_action_id BIGINT NULL COMMENT '关联Maker-Checker复核动作ID(对齐 t_approval_action.action_id)',
    created_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY uk_recon_file_batch_ref (file_date, batch_no, business_ref_no),
    INDEX idx_recon_status_date (break_status, file_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='日终对账差异池表';

-- 2. 存量表幂等升级补列/补索引（兼容极早期已存在部分列的环境）
DELIMITER $$

DROP PROCEDURE IF EXISTS _v005_add_column_if_not_exists$$
CREATE PROCEDURE _v005_add_column_if_not_exists(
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

DROP PROCEDURE IF EXISTS _v005_add_unique_index_if_not_exists$$
CREATE PROCEDURE _v005_add_unique_index_if_not_exists(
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
        SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` ADD UNIQUE KEY `', p_index_name, '` (', p_index_cols, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DROP PROCEDURE IF EXISTS _v005_add_index_if_not_exists$$
CREATE PROCEDURE _v005_add_index_if_not_exists(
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

CALL _v005_add_column_if_not_exists('t_recon_break', 'file_date', "DATE NOT NULL COMMENT '对账文件营业日期'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'batch_no', "VARCHAR(64) NOT NULL COMMENT '对账批次号'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'quota_id', "BIGINT NULL COMMENT '关联额度节点ID(对齐 t_credit_quota.quota_id)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'business_ref_no', "VARCHAR(100) NOT NULL COMMENT '业务参考号(对齐 t_credit_occupancy.business_ref_no)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'system_confirmed_amt', "DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '本系统实占已确认金额(元)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'core_amt', "DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '核心系统账面金额(元)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'diff_amt', "DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '差异金额(元，core_amt - system_confirmed_amt)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'excluded_pre_occupied_amt', "DECIMAL(20,2) NOT NULL DEFAULT 0.00 COMMENT '剔除未入账预占金额(元)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'break_status', "VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT '差异状态(OPEN/RESOLVED/IGNORED)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'resolved_by', "VARCHAR(64) NULL COMMENT '处置/复核人账号'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'resolved_action_id', "BIGINT NULL COMMENT '关联Maker-Checker复核动作ID(对齐 t_approval_action.action_id)'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'created_time', "TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间'")$$
CALL _v005_add_column_if_not_exists('t_recon_break', 'updated_time', "TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间'")$$

CALL _v005_add_unique_index_if_not_exists('t_recon_break', 'uk_recon_file_batch_ref', '`file_date`, `batch_no`, `business_ref_no`')$$
CALL _v005_add_index_if_not_exists('t_recon_break', 'idx_recon_status_date', '`break_status`, `file_date`')$$

-- 3. 清理临时存储过程
DROP PROCEDURE IF EXISTS _v005_add_column_if_not_exists$$
DROP PROCEDURE IF EXISTS _v005_add_unique_index_if_not_exists$$
DROP PROCEDURE IF EXISTS _v005_add_index_if_not_exists$$

DELIMITER ;

-- ============================================================================
-- 4. 只读校验 SQL（执行后核对输出）
-- ============================================================================
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_recon_break'
ORDER BY ORDINAL_POSITION;

SELECT
    INDEX_NAME,
    NON_UNIQUE,
    GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') AS index_columns
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_recon_break'
  AND INDEX_NAME IN ('uk_recon_file_batch_ref', 'idx_recon_status_date')
GROUP BY INDEX_NAME, NON_UNIQUE
ORDER BY INDEX_NAME;

SELECT
    COUNT(*) AS total_breaks,
    SUM(CASE WHEN break_status = 'OPEN' THEN 1 ELSE 0 END) AS open_cnt,
    SUM(CASE WHEN break_status = 'RESOLVED' THEN 1 ELSE 0 END) AS resolved_cnt,
    SUM(CASE WHEN break_status = 'IGNORED' THEN 1 ELSE 0 END) AS ignored_cnt,
    SUM(CASE WHEN break_status NOT IN ('OPEN', 'RESOLVED', 'IGNORED') THEN 1 ELSE 0 END) AS invalid_status_cnt
FROM t_recon_break;
