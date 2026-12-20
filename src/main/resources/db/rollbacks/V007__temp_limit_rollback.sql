-- ============================================================================
-- V007 回滚脚本: 移除 t_credit_quota 临时额度列与索引
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: 通过 information_schema 检查索引/列是否存在后动态删除
-- 注意: 仅在回滚 V007 且确认无线上代码依赖临时额度字段时执行
-- ============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v007_rb_drop_index_if_exists$$
CREATE PROCEDURE _v007_rb_drop_index_if_exists(
    IN p_table_name VARCHAR(64),
    IN p_index_name VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table_name
          AND INDEX_NAME = p_index_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` DROP INDEX `', p_index_name, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DROP PROCEDURE IF EXISTS _v007_rb_drop_column_if_exists$$
CREATE PROCEDURE _v007_rb_drop_column_if_exists(
    IN p_table_name VARCHAR(64),
    IN p_column_name VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table_name
          AND COLUMN_NAME = p_column_name
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table_name, '` DROP COLUMN `', p_column_name, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CALL _v007_rb_drop_index_if_exists('t_credit_quota', 'idx_quota_temp_expire')$$
CALL _v007_rb_drop_column_if_exists('t_credit_quota', 'temp_status')$$
CALL _v007_rb_drop_column_if_exists('t_credit_quota', 'temp_expire_date')$$
CALL _v007_rb_drop_column_if_exists('t_credit_quota', 'temp_limit_amt')$$

DROP PROCEDURE IF EXISTS _v007_rb_drop_index_if_exists$$
DROP PROCEDURE IF EXISTS _v007_rb_drop_column_if_exists$$

DELIMITER ;
