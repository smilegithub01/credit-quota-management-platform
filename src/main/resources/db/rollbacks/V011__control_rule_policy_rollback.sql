-- ============================================================================
-- V011 回滚脚本：删除 t_control_rule_policy 表
-- 注意: 回滚脚本位于 db/rollbacks/，严禁放入 db/migrations/。
-- 执行前备份提醒:
--   mysqldump -u <user> -p --default-character-set=utf8mb4 <db_name> t_control_rule_policy \
--     > backup_v011_policy_before_rollback.sql
-- ============================================================================

SET NAMES utf8mb4;

-- 只读检查当前策略条数
SELECT COUNT(*) AS policy_row_count FROM t_control_rule_policy;

DROP TABLE IF EXISTS t_control_rule_policy;
