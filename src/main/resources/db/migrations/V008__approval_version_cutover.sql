-- ============================================================================
-- V008: 批复版本切换 (Approval Version Cutover) DDL 迁移
-- 目标表: t_credit_approval
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: 通过 information_schema 检查列/索引是否存在后动态执行，可安全重复执行
--
-- 与需求假设对齐说明（以实库 schema.sql 为准）:
--   1. t_credit_approval.approval_id 实际主键类型为 BIGINT AUTO_INCREMENT，
--      因此 supersedes_approval_id 对齐定义为 BIGINT NULL（而非 VARCHAR(64)）。
--   2. t_credit_approval.approval_status 已在 V001 基线表中存在，类型为
--      VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'，且已存在索引 idx_approval_status。
--      为避免缩窄列宽导致既有状态（如 CANCELLED/REPLACED）或历史数据受损，
--      本脚本保留 VARCHAR(32) 定义，仅在列缺失时幂等补建，并兜底回填空值为 'ACTIVE'。
--   3. t_credit_approval.version 为既有乐观锁版本号，本次新增 version_no 表示业务批复版本号。
-- ============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v008_add_column_if_not_exists$$
CREATE PROCEDURE _v008_add_column_if_not_exists(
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

DROP PROCEDURE IF EXISTS _v008_add_index_if_not_exists$$
CREATE PROCEDURE _v008_add_index_if_not_exists(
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

-- 1. t_credit_approval 幂等新增版本切换字段
CALL _v008_add_column_if_not_exists(
    't_credit_approval',
    'version_no',
    "INT NOT NULL DEFAULT 1 COMMENT '批复业务版本号(从1递增，区别于乐观锁version)'"
)$$

CALL _v008_add_column_if_not_exists(
    't_credit_approval',
    'supersedes_approval_id',
    "BIGINT NULL COMMENT '所替代的旧批复ID(对齐 approval_id BIGINT)'"
)$$

-- 兜底：若极早期库缺失 approval_status，按 V001 兼容宽度 VARCHAR(32) 补齐
CALL _v008_add_column_if_not_exists(
    't_credit_approval',
    'approval_status',
    "VARCHAR(32) NOT NULL DEFAULT 'ACTIVE' COMMENT '批复状态(ACTIVE/SUPERSEDED/RUNOFF等，兼容历史DRAFT/FROZEN/EXPIRED/CANCELLED/REPLACED)'"
)$$

-- 2. t_credit_approval 幂等新增版本切换查询索引
CALL _v008_add_index_if_not_exists(
    't_credit_approval',
    'idx_approval_status',
    '`approval_status`'
)$$

CALL _v008_add_index_if_not_exists(
    't_credit_approval',
    'idx_approval_supersedes',
    '`supersedes_approval_id`'
)$$

CALL _v008_add_index_if_not_exists(
    't_credit_approval',
    'idx_approval_cust_status_ver',
    '`customer_id`, `approval_status`, `version_no`'
)$$

-- 3. 清理临时存储过程
DROP PROCEDURE IF EXISTS _v008_add_column_if_not_exists$$
DROP PROCEDURE IF EXISTS _v008_add_index_if_not_exists$$

DELIMITER ;

-- ============================================================================
-- 4. 存量批复回填（确保存量均回填 version_no = 1 且 approval_status = 'ACTIVE'）
-- ============================================================================
UPDATE t_credit_approval
SET version_no = 1
WHERE version_no IS NULL OR version_no <= 0;

UPDATE t_credit_approval
SET approval_status = 'ACTIVE'
WHERE approval_status IS NULL OR TRIM(approval_status) = '';

-- ============================================================================
-- 5. 只读校验 SQL（执行后核对输出）
-- ============================================================================
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_credit_approval'
  AND COLUMN_NAME IN ('approval_id', 'version_no', 'supersedes_approval_id', 'approval_status')
ORDER BY ORDINAL_POSITION;

SELECT INDEX_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX SEPARATOR ',') AS index_columns
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 't_credit_approval'
  AND INDEX_NAME IN ('idx_approval_status', 'idx_approval_supersedes', 'idx_approval_cust_status_ver')
GROUP BY INDEX_NAME
ORDER BY INDEX_NAME;

SELECT
    COUNT(*) AS total_approvals,
    SUM(CASE WHEN version_no = 1 THEN 1 ELSE 0 END) AS version_1_cnt,
    SUM(CASE WHEN version_no IS NULL OR version_no <= 0 THEN 1 ELSE 0 END) AS bad_version_cnt,
    SUM(CASE WHEN approval_status = 'ACTIVE' THEN 1 ELSE 0 END) AS active_cnt,
    SUM(CASE WHEN approval_status IS NULL OR TRIM(approval_status) = '' THEN 1 ELSE 0 END) AS empty_status_cnt
FROM t_credit_approval;

-- 断言：不存在自引用替代关系
SELECT COUNT(*) AS self_supersede_cnt
FROM t_credit_approval
WHERE supersedes_approval_id IS NOT NULL
  AND supersedes_approval_id = approval_id;
