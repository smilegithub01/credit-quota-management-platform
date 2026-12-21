-- ============================================================================
-- V009: 扩展 t_customer_info.customer_type 支持 'GROUP'（集团客户母体）
-- 目标表: t_customer_info
-- 兼容范围: MySQL 5.7+ / 8.0+ (InnoDB, utf8mb4)
-- 幂等性: 通过 information_schema 检查 COLUMN_TYPE 是否已含 'GROUP'，可安全重复执行
--
-- 执行前提醒（先库后码）:
--   1. 请先备份目标表：
--      mysqldump -u <user> -p <db_name> t_customer_info > backup_t_customer_info_before_v009.sql
--   2. 本项目保持 spring.flyway.enabled=false、spring.sql.init.mode=never，
--      请通过 MySQL 客户端或运维平台手工执行本脚本，验证通过后再发布 PR-2 后端代码。
--   3. 注意：本库历史脚本 V005（日终差异池）晚于 V006–V008 合入；本脚本版本号为 V009，
--      严格排在 V008 之后，不存在乱序冲突。
-- ============================================================================

DELIMITER $$

DROP PROCEDURE IF EXISTS _v009_extend_customer_type_enum$$
CREATE PROCEDURE _v009_extend_customer_type_enum()
BEGIN
    DECLARE v_col_type VARCHAR(255);

    SELECT COLUMN_TYPE
      INTO v_col_type
      FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE()
       AND TABLE_NAME = 't_customer_info'
       AND COLUMN_NAME = 'customer_type'
     LIMIT 1;

    IF v_col_type IS NOT NULL AND v_col_type NOT LIKE '%''GROUP''%' THEN
        ALTER TABLE t_customer_info
            MODIFY COLUMN customer_type
                ENUM('ENTERPRISE', 'INDIVIDUAL', 'FINANCIAL', 'GOVERNMENT', 'GROUP')
                NOT NULL COMMENT '客户类型(ENTERPRISE/INDIVIDUAL/FINANCIAL/GOVERNMENT/GROUP)';
    END IF;
END$$

CALL _v009_extend_customer_type_enum()$$
DROP PROCEDURE IF EXISTS _v009_extend_customer_type_enum$$

DELIMITER ;

-- ============================================================================
-- 只读校验 SQL（执行后手工核对）
-- ============================================================================
-- 1) 确认 customer_type 枚举已包含 'GROUP'：
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 't_customer_info'
   AND COLUMN_NAME = 'customer_type';

-- 2) 确认存量客户类型分布正常：
SELECT customer_type, COUNT(*) AS cnt
  FROM t_customer_info
 GROUP BY customer_type
 ORDER BY customer_type;
