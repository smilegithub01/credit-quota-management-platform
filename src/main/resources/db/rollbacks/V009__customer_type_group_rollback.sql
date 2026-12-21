-- ============================================================================
-- V009 回滚脚本: 将 t_customer_info.customer_type ENUM 收缩回原 4 值
-- 放置位置: db/rollbacks/（严禁放入 db/migrations/）
--
-- 回滚前提:
--   1. 若库中仍存在 customer_type = 'GROUP' 的记录，请先执行 V010 回滚或迁移这些记录，
--      否则 ALTER TABLE 将失败或截断数据。
--   2. 建议执行前再次确认备份可用。
-- ============================================================================

-- 只读前置检查（必须返回 0 才允许执行下面的 ALTER TABLE）
SELECT COUNT(*) AS group_customer_cnt
  FROM t_customer_info
 WHERE customer_type = 'GROUP';

-- 若上方查询结果为 0，取消注释并执行以下回滚语句：
-- ALTER TABLE t_customer_info
--     MODIFY COLUMN customer_type
--         ENUM('ENTERPRISE', 'INDIVIDUAL', 'FINANCIAL', 'GOVERNMENT')
--         NOT NULL COMMENT '客户类型';

-- 回滚后校验
-- SELECT COLUMN_TYPE
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME = 't_customer_info'
--    AND COLUMN_NAME = 'customer_type';
