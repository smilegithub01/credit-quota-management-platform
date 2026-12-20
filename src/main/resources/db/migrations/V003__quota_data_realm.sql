-- =============================================================================
-- V003__quota_data_realm.sql
-- 阶段 A · A-1: 为 t_credit_quota 增加数据域隔离字段 data_realm 并联合回填 SIM
-- 适用版本: MySQL 5.7+ / MySQL 8.0+ (InnoDB, utf8mb4)
-- 前置条件: 已执行 V001__p0_schema.sql、V002__backfill_quota_defaults.sql（先库后码，幂等可重复执行）
-- 约束:
--   1. spring.sql.init.mode 与 spring.flyway.enabled 保持关闭，由运维/Railway 控制台显式执行本脚本
--   2. 严禁执行 src/main/resources/db/migration_to_optimized_schema.sql
--   3. 实际表结构说明：t_credit_quota 不含 quota_code / quota_name 列，对应识别列为
--      quota_type、quota_subtype、node_code、product_code、approval_no、created_by，
--      并关联 t_customer_info.customer_id / customer_name 联合判定 SIM，避免漏标
--   4. 本脚本仅变更数据域标记，不修改任何金额/余额/占用字段
--   5. 回填支持沿 parent_quota_id 多轮双向传播（祖先 -> 子节点、子节点 -> 祖先），
--      确保 #186 DEMO_GRP_* 等集团演示节点及整条父子链统一落入 SIM 域
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 幂等 DDL 与多轮传播辅助存储过程（脚本末尾自动 DROP，不污染目标库）
-- -----------------------------------------------------------------------------
DELIMITER $$

DROP PROCEDURE IF EXISTS _v003_add_column_if_not_exists $$
CREATE PROCEDURE _v003_add_column_if_not_exists(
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

DROP PROCEDURE IF EXISTS _v003_add_index_if_not_exists $$
CREATE PROCEDURE _v003_add_index_if_not_exists(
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

DROP PROCEDURE IF EXISTS _v003_propagate_data_realm $$
CREATE PROCEDURE _v003_propagate_data_realm()
BEGIN
    DECLARE v_changed INT DEFAULT 0;
    DECLARE v_down INT DEFAULT 0;
    DECLARE v_up INT DEFAULT 0;
    DECLARE v_iter INT DEFAULT 0;

    REPEAT
        SET v_iter = v_iter + 1;

        -- 向下传播：父节点为 SIM 时，所有子节点同步标为 SIM
        UPDATE t_credit_quota c
        INNER JOIN t_credit_quota p ON c.parent_quota_id = p.quota_id
        SET c.data_realm = 'SIM'
        WHERE p.data_realm = 'SIM'
          AND c.data_realm <> 'SIM';
        SET v_down = ROW_COUNT();

        -- 向上传播：子节点为 SIM 时，祖先父节点同步标为 SIM（防止遗留跨 realm 父子链）
        UPDATE t_credit_quota p
        INNER JOIN t_credit_quota c ON c.parent_quota_id = p.quota_id
        SET p.data_realm = 'SIM'
        WHERE c.data_realm = 'SIM'
          AND p.data_realm <> 'SIM';
        SET v_up = ROW_COUNT();

        SET v_changed = v_down + v_up;
    UNTIL v_changed = 0 OR v_iter >= 20
    END REPEAT;
END $$

DELIMITER ;

-- =============================================================================
-- 一、扩展 t_credit_quota.data_realm 字段及索引
-- =============================================================================
CALL _v003_add_column_if_not_exists(
    't_credit_quota',
    'data_realm',
    'VARCHAR(16) NOT NULL DEFAULT ''STORY'' COMMENT ''数据域(STORY:正式基准故事线/SIM:演练与演示数据)'' AFTER `quota_status`'
);

CALL _v003_add_index_if_not_exists('t_credit_quota', 'idx_quota_data_realm', '`data_realm`');
CALL _v003_add_index_if_not_exists('t_credit_quota', 'idx_quota_customer_realm', '`customer_id`, `data_realm`');

-- =============================================================================
-- 二、联合回填 SIM（严禁仅查 quota_type LIKE 'DEMO_%'）
-- =============================================================================

-- 2.1 兜底清理空值/非法值为 STORY
UPDATE t_credit_quota
SET data_realm = 'STORY'
WHERE data_realm IS NULL
   OR data_realm = ''
   OR data_realm NOT IN ('STORY', 'SIM');

-- 2.2 联合额度自身全部识别字段（quota_type / quota_subtype / node_code / product_code / approval_no / created_by）
--     及客户表（t_customer_info.customer_id / customer_name）DEMO_ / SIM_ 前缀回填 SIM
UPDATE t_credit_quota q
LEFT JOIN t_customer_info ci ON q.customer_id = ci.customer_id
SET q.data_realm = 'SIM'
WHERE q.data_realm <> 'SIM'
  AND (
      q.quota_type LIKE 'DEMO_%'
      OR q.quota_type LIKE 'SIM_%'
      OR COALESCE(q.quota_subtype, '') LIKE 'DEMO_%'
      OR COALESCE(q.quota_subtype, '') LIKE 'SIM_%'
      OR COALESCE(q.node_code, '') LIKE 'DEMO_%'
      OR COALESCE(q.node_code, '') LIKE 'SIM_%'
      OR COALESCE(q.product_code, '') LIKE 'DEMO_%'
      OR COALESCE(q.product_code, '') LIKE 'SIM_%'
      OR COALESCE(q.approval_no, '') LIKE 'DEMO_%'
      OR COALESCE(q.approval_no, '') LIKE 'SIM_%'
      OR COALESCE(q.created_by, '') = 'DEMO'
      OR q.customer_id LIKE 'DEMO_%'
      OR q.customer_id LIKE 'SIM_%'
      OR COALESCE(ci.customer_name, '') LIKE 'DEMO_%'
      OR COALESCE(ci.customer_name, '') LIKE 'SIM_%'
  );

-- 2.3 多轮双向传播至子节点与祖先父链（确保 #186 DEMO_GRP_* 等不漏标、零跨 realm 父子链）
CALL _v003_propagate_data_realm();

-- 清理临时辅助存储过程
DROP PROCEDURE IF EXISTS _v003_add_column_if_not_exists;
DROP PROCEDURE IF EXISTS _v003_add_index_if_not_exists;
DROP PROCEDURE IF EXISTS _v003_propagate_data_realm;

-- =============================================================================
-- 三、只读校验 SQL（执行后人工核对结果，必须满足断言）
-- =============================================================================

-- 3.1 按 data_realm 汇总分布
SELECT
    data_realm,
    COUNT(*)                                AS quota_cnt,
    SUM(COALESCE(total_quota, 0.00))        AS sum_total_quota,
    SUM(COALESCE(used_quota, 0.00))         AS sum_used_quota
FROM t_credit_quota
GROUP BY data_realm
ORDER BY data_realm;

-- 3.2 断言：零跨 realm 父子关系（cross_realm_cnt 必须为 0！）
SELECT
    COUNT(*) AS cross_realm_cnt,
    CASE WHEN COUNT(*) = 0 THEN 'PASS' ELSE 'FAIL' END AS assertion_result
FROM t_credit_quota c
INNER JOIN t_credit_quota p ON c.parent_quota_id = p.quota_id
WHERE c.data_realm <> p.data_realm;

-- 3.3 跨 realm 违规明细（正常应返回 0 行）
SELECT
    c.quota_id       AS child_quota_id,
    c.customer_id    AS child_customer_id,
    c.quota_type     AS child_quota_type,
    c.data_realm     AS child_realm,
    p.quota_id       AS parent_quota_id,
    p.customer_id    AS parent_customer_id,
    p.quota_type     AS parent_quota_type,
    p.data_realm     AS parent_realm
FROM t_credit_quota c
INNER JOIN t_credit_quota p ON c.parent_quota_id = p.quota_id
WHERE c.data_realm <> p.data_realm;

-- 3.4 提示性检查：孤儿 parent_quota_id（父节点已不存在，供人工核查）
SELECT
    c.quota_id,
    c.customer_id,
    c.quota_type,
    c.parent_quota_id,
    c.data_realm
FROM t_credit_quota c
LEFT JOIN t_credit_quota p ON c.parent_quota_id = p.quota_id
WHERE c.parent_quota_id IS NOT NULL
  AND p.quota_id IS NULL;
