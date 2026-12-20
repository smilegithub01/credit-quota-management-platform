-- =============================================================================
-- V001__p0_schema_rollback.sql
-- Batch 1 · PR-1A: V001__p0_schema.sql 回滚脚本（幂等可重复执行）
-- 适用版本: MySQL 5.7+ / MySQL 8.0+
-- 注意:
--   1. 执行前请确认已备份数据，删除新建表会丢失其中已写入的数据
--   2. 按外键反向依赖顺序删除 12 张新建表，随后移除 t_credit_quota 新增索引与列
--   3. 不触碰原有 t_credit_quota 列与 48 条种子数据
-- =============================================================================

-- =============================================================================
-- 一、按反向依赖顺序删除 12 张新建表
-- =============================================================================
DROP TABLE IF EXISTS t_precheck_snapshot;
DROP TABLE IF EXISTS t_credit_renewal_mapping;
DROP TABLE IF EXISTS t_integration_message_log;
DROP TABLE IF EXISTS t_fx_rate;
DROP TABLE IF EXISTS t_credit_ledger_txn;
DROP TABLE IF EXISTS t_mitigant_allocation;
DROP TABLE IF EXISTS t_mitigant_ledger;
DROP TABLE IF EXISTS t_credit_node_lock;
DROP TABLE IF EXISTS t_credit_occupancy;
DROP TABLE IF EXISTS t_credit_approval_cross_rule;
DROP TABLE IF EXISTS t_credit_approval_cp;
DROP TABLE IF EXISTS t_credit_approval;

-- =============================================================================
-- 二、移除 t_credit_quota 新增索引与扩展列（幂等）
-- =============================================================================
DELIMITER $$

DROP PROCEDURE IF EXISTS _v001_drop_index_if_exists $$
CREATE PROCEDURE _v001_drop_index_if_exists(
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

DROP PROCEDURE IF EXISTS _v001_drop_column_if_exists $$
CREATE PROCEDURE _v001_drop_column_if_exists(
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

-- 2.1 移除索引
CALL _v001_drop_index_if_exists('t_credit_quota', 'uk_quota_node_code');
CALL _v001_drop_index_if_exists('t_credit_quota', 'idx_quota_approval_id');
CALL _v001_drop_index_if_exists('t_credit_quota', 'idx_quota_approval_no');
CALL _v001_drop_index_if_exists('t_credit_quota', 'idx_quota_product_code');

-- 2.2 移除扩展列（批复/节点标识）
CALL _v001_drop_column_if_exists('t_credit_quota', 'approval_id');
CALL _v001_drop_column_if_exists('t_credit_quota', 'approval_no');
CALL _v001_drop_column_if_exists('t_credit_quota', 'node_code');
CALL _v001_drop_column_if_exists('t_credit_quota', 'product_code');
CALL _v001_drop_column_if_exists('t_credit_quota', 'risk_category');
CALL _v001_drop_column_if_exists('t_credit_quota', 'revolving_type');
CALL _v001_drop_column_if_exists('t_credit_quota', 'mitigant_mode');

-- 2.3 移除扩展列（限额比例）
CALL _v001_drop_column_if_exists('t_credit_quota', 'exposure_limit_amt');
CALL _v001_drop_column_if_exists('t_credit_quota', 'low_risk_limit_amt');
CALL _v001_drop_column_if_exists('t_credit_quota', 'ccf_rate');
CALL _v001_drop_column_if_exists('t_credit_quota', 'min_margin_ratio');
CALL _v001_drop_column_if_exists('t_credit_quota', 'margin_check_scope');

-- 2.4 移除扩展列（三时间轴）
CALL _v001_drop_column_if_exists('t_credit_quota', 'single_biz_max_maturity');
CALL _v001_drop_column_if_exists('t_credit_quota', 'max_tenor_days');
CALL _v001_drop_column_if_exists('t_credit_quota', 'quota_clean_up_date');

-- 2.5 移除扩展列（四元账本列）
CALL _v001_drop_column_if_exists('t_credit_quota', 'pre_occupied_nominal');
CALL _v001_drop_column_if_exists('t_credit_quota', 'confirmed_nominal');
CALL _v001_drop_column_if_exists('t_credit_quota', 'nominal_occupied');
CALL _v001_drop_column_if_exists('t_credit_quota', 'mitigant_deducted');
CALL _v001_drop_column_if_exists('t_credit_quota', 'excess_mitigant_amt');
CALL _v001_drop_column_if_exists('t_credit_quota', 'pre_occupied_exposure');
CALL _v001_drop_column_if_exists('t_credit_quota', 'confirmed_exposure');
CALL _v001_drop_column_if_exists('t_credit_quota', 'exposure_occupied');
CALL _v001_drop_column_if_exists('t_credit_quota', 'over_limit_amt');
CALL _v001_drop_column_if_exists('t_credit_quota', 'nominal_over_limit_amt');
CALL _v001_drop_column_if_exists('t_credit_quota', 'available_exposure');
CALL _v001_drop_column_if_exists('t_credit_quota', 'cumulative_drawn_nominal');
CALL _v001_drop_column_if_exists('t_credit_quota', 'cumulative_drawn_exposure');
CALL _v001_drop_column_if_exists('t_credit_quota', 'pool_mitigant_net_cny');

-- 2.6 移除扩展列（并发/版本）
CALL _v001_drop_column_if_exists('t_credit_quota', 'last_event_version');
CALL _v001_drop_column_if_exists('t_credit_quota', 'version');

-- 清理临时辅助存储过程
DROP PROCEDURE IF EXISTS _v001_drop_index_if_exists;
DROP PROCEDURE IF EXISTS _v001_drop_column_if_exists;
