-- =============================================================================
-- V004__lock_cure_and_index_op_rollback.sql
-- 阶段 A · A-1: V004__lock_cure_and_index_op.sql 回滚脚本
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 注意: 仅在确认应用代码已回退、不再引用 cure_deadline 与 compare_op 列时执行
-- =============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v004_rb_drop_index_if_exists $$
CREATE PROCEDURE _v004_rb_drop_index_if_exists(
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

DROP PROCEDURE IF EXISTS _v004_rb_drop_column_if_exists $$
CREATE PROCEDURE _v004_rb_drop_column_if_exists(
    IN p_table VARCHAR(64),
    IN p_column VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND COLUMN_NAME = p_column
    ) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` DROP COLUMN `', p_column, '`');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END $$

DELIMITER ;

CALL _v004_rb_drop_index_if_exists('t_credit_node_lock', 'idx_node_lock_cure_deadline');
CALL _v004_rb_drop_column_if_exists('t_credit_node_lock', 'cure_deadline');
CALL _v004_rb_drop_column_if_exists('t_risk_monitoring_index', 'compare_op');

DROP PROCEDURE IF EXISTS _v004_rb_drop_index_if_exists;
DROP PROCEDURE IF EXISTS _v004_rb_drop_column_if_exists;
