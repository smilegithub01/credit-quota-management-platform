-- =============================================================================
-- V006__approval_action_rollback.sql
-- 阶段 B1 · B1-1: V006__approval_action.sql 回滚脚本（幂等可重复执行）
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 注意:
--   1. 执行前请确认已备份数据且应用代码不再引用 t_approval_action
--   2. 本文件位于 db/rollbacks/，不纳入 Flyway classpath:db/migrations 扫描
-- =============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v006_rb_drop_index_if_exists $$
CREATE PROCEDURE _v006_rb_drop_index_if_exists(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND INDEX_NAME = p_index
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP INDEX `', p_index, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DELIMITER ;

-- 一、移除 t_credit_approval_cp 新增的两个复合索引
CALL _v006_rb_drop_index_if_exists('t_credit_approval_cp', 'idx_cp_quota_cat_status');
CALL _v006_rb_drop_index_if_exists('t_credit_approval_cp', 'idx_cp_approval_cat_status');

DROP PROCEDURE IF EXISTS _v006_rb_drop_index_if_exists;

-- 二、删除 t_approval_action 表
DROP TABLE IF EXISTS t_approval_action;
