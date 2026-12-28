SET NAMES utf8mb4;
-- 回滚前归档审计信息，删除列将丢失来源及摘要。

SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 't_sys_operation_log' AND column_name = 'source'
), 'ALTER TABLE t_sys_operation_log DROP COLUMN source', 'SELECT 1');
PREPARE audit_stmt FROM @ddl;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;

SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 't_sys_operation_log' AND column_name = 'change_summary'
), 'ALTER TABLE t_sys_operation_log DROP COLUMN change_summary', 'SELECT 1');
PREPARE audit_stmt FROM @ddl;
EXECUTE audit_stmt;
DEALLOCATE PREPARE audit_stmt;
