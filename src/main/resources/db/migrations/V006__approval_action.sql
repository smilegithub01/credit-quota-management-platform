-- =============================================================================
-- V006__approval_action.sql
-- 阶段 B1 · B1-1: Maker-Checker 双人复核表 t_approval_action 及 CP 门禁复合索引
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 前置条件: 已执行 V001__p0_schema.sql、V002__backfill_quota_defaults.sql、
--           V003__quota_data_realm.sql、V004__lock_cure_and_index_op.sql
-- 约束:
--   1. spring.sql.init.mode 与 spring.flyway.enabled 保持关闭，先库后码由运维/Railway 显式执行
--   2. 严禁执行 src/main/resources/db/migration_to_optimized_schema.sql
--   3. CHECK (requested_by <> confirmed_by) 在 MySQL >= 8.0.16 强制生效；
--      MySQL 5.7 会解析但忽略 CHECK，故应用层必须同时强制防自审与 Checker 角色校验
--   4. 实库 t_credit_approval_cp 类别列名为 cp_category（无 cp_stage）
-- =============================================================================

-- =============================================================================
-- 一、创建 Maker-Checker 双人复核动作表 t_approval_action（完整 15 列 + 4 个二级索引 + CHECK）
-- =============================================================================
CREATE TABLE IF NOT EXISTS t_approval_action (
    action_id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '复核动作ID',
    target_type VARCHAR(32) NOT NULL COMMENT '目标类型(CP/LOCK/QUOTA/TEMP_LIMIT/RECON/APPROVAL)',
    target_id VARCHAR(64) NOT NULL COMMENT '目标对象ID',
    action VARCHAR(32) NOT NULL COMMENT '动作类型(WAIVE/SATISFY/UNLOCK/TEMP_LIMIT_ADD/RECON_CLEAR/CUTOVER等)',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '状态(PENDING/APPROVED/REJECTED/CANCELLED/EXPIRED)',
    expected_version INT NOT NULL DEFAULT 0 COMMENT '提交时目标对象乐观锁版本号',
    before_state TEXT NULL COMMENT '变更前状态快照(TEXT兼容MySQL5.7/8.0)',
    after_state TEXT NULL COMMENT '变更后状态快照(TEXT兼容MySQL5.7/8.0)',
    payload_json TEXT NULL COMMENT '动作参数载荷JSON(TEXT兼容MySQL5.7/8.0)',
    evidence_ref VARCHAR(255) NULL COMMENT '佐证材料引用/附件索引',
    reason VARCHAR(1000) NOT NULL COMMENT '申请/复核原因说明',
    requested_by VARCHAR(64) NOT NULL COMMENT '经办人(Maker)账号',
    confirmed_by VARCHAR(64) NULL COMMENT '复核人(Checker)账号(非空时严禁等于requested_by)',
    requested_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
    confirmed_time TIMESTAMP NULL COMMENT '复核完成时间',
    INDEX idx_aa_target_status (target_type, target_id, status),
    INDEX idx_aa_status_req_time (status, requested_time),
    INDEX idx_aa_requested_by (requested_by),
    INDEX idx_aa_confirmed_by (confirmed_by),
    -- 防自审数据库约束：MySQL >= 8.0.16 强制生效；confirmed_by IS NULL 时判定为 UNKNOWN 允许落库
    CONSTRAINT chk_approval_action_maker_checker CHECK (requested_by <> confirmed_by)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Maker-Checker双人复核动作表';

-- =============================================================================
-- 二、幂等补齐 t_credit_approval_cp 复合索引（实库列名为 cp_category，无 cp_stage）
-- =============================================================================
DELIMITER $$

DROP PROCEDURE IF EXISTS _v006_add_index_if_not_exists $$
CREATE PROCEDURE _v006_add_index_if_not_exists(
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

CALL _v006_add_index_if_not_exists(
    't_credit_approval_cp',
    'idx_cp_approval_cat_status',
    '`approval_id`, `cp_category`, `cp_status`'
);

CALL _v006_add_index_if_not_exists(
    't_credit_approval_cp',
    'idx_cp_quota_cat_status',
    '`quota_id`, `cp_category`, `cp_status`'
);

DROP PROCEDURE IF EXISTS _v006_add_index_if_not_exists;

-- =============================================================================
-- 三、只读校验 SQL（执行后人工核对结果）
-- =============================================================================

-- 3.1 核验 t_approval_action 列数（应为 15 列）
SELECT
    COUNT(*) AS column_cnt,
    CASE WHEN COUNT(*) = 15 THEN 'PASS' ELSE 'FAIL' END AS assertion_result
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_approval_action';

-- 3.2 核验 t_approval_action 索引明细（应含主键 + 4 个二级索引）
SELECT
    INDEX_NAME,
    GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') AS index_cols
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_approval_action'
GROUP BY INDEX_NAME
ORDER BY INDEX_NAME;

-- 3.3 核验 CHECK 约束是否存在（MySQL >= 8.0.16 应返回 chk_approval_action_maker_checker）
SELECT
    CONSTRAINT_NAME,
    CONSTRAINT_TYPE
FROM information_schema.TABLE_CONSTRAINTS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_approval_action'
  AND CONSTRAINT_TYPE = 'CHECK';

-- 3.4 核验 t_credit_approval_cp 两个新复合索引是否已就绪
SELECT
    INDEX_NAME,
    GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') AS index_cols
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_credit_approval_cp'
  AND INDEX_NAME IN ('idx_cp_approval_cat_status', 'idx_cp_quota_cat_status')
GROUP BY INDEX_NAME
ORDER BY INDEX_NAME;
