-- ============================================================================
-- V008 回滚脚本: 移除 t_credit_approval 版本切换新增索引与列
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: 通过 information_schema 检查索引/列是否存在后动态删除
-- 注意: 仅移除 V008 新增的 version_no、supersedes_approval_id 及两个新索引；
--       保留 V001 基线既有的 approval_status 列与 idx_approval_status 索引，避免破坏存量表结构。
-- ============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v008_rb_drop_index_if_exists$$
CREATE PROCEDURE _v008_rb_drop_index_if_exists(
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

DROP PROCEDURE IF EXISTS _v008_rb_drop_column_if_exists$$
CREATE PROCEDURE _v008_rb_drop_column_if_exists(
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

CALL _v008_rb_drop_index_if_exists('t_credit_approval', 'idx_approval_cust_status_ver')$$
CALL _v008_rb_drop_index_if_exists('t_credit_approval', 'idx_approval_supersedes')$$
CALL _v008_rb_drop_column_if_exists('t_credit_approval', 'supersedes_approval_id')$$
CALL _v008_rb_drop_column_if_exists('t_credit_approval', 'version_no')$$

DROP PROCEDURE IF EXISTS _v008_rb_drop_index_if_exists$$
DROP PROCEDURE IF EXISTS _v008_rb_drop_column_if_exists$$

DELIMITER ;
