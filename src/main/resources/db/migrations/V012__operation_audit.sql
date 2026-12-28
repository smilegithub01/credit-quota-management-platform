SET NAMES utf8mb4;
-- 先执行本迁移，再部署写审计代码。历史记录保留空值。

SET @ddl = IF(NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 't_sys_operation_log' AND column_name = 'source'
), 'ALTER TABLE t_sys_operation_log ADD COLUMN source VARCHAR(128) COMMENT ''认证来源''', 'SELECT 1');
PREPARE audit_stmt FROM @ddl;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;

SET @ddl = IF(NOT EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 't_sys_operation_log' AND column_name = 'change_summary'
), 'ALTER TABLE t_sys_operation_log ADD COLUMN change_summary TEXT COMMENT ''请求操作及脱敏变更摘要''', 'SELECT 1');
PREPARE audit_stmt FROM @ddl;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;
