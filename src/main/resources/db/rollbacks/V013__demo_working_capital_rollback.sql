SET NAMES utf8mb4;
-- 同一独立会话显式设置 @uqms_demo_write = 1。仅撤销未变更、无业务引用的本次种子。
DROP PROCEDURE IF EXISTS _v013_rollback_working_capital;
DELIMITER //
CREATE PROCEDURE _v013_rollback_working_capital()
SQL SECURITY INVOKER
undo_seed: BEGIN
    DECLARE child_id BIGINT;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;
    IF COALESCE(@uqms_demo_write, 0) <> 1 THEN LEAVE undo_seed; END IF;
    START TRANSACTION;
    SELECT quota_id INTO child_id FROM t_credit_quota
     WHERE node_code = 'V013_CUST0001_WC' AND customer_id = 'CUST0001'
       AND parent_quota_id = 1 AND quota_level = 'PRODUCT' AND quota_type = 'WORKING_CAPITAL'
       FOR UPDATE;
    IF child_id IS NOT NULL THEN
        IF EXISTS (SELECT 1 FROM t_credit_quota WHERE parent_quota_id = child_id)
           OR EXISTS (SELECT 1 FROM t_quota_usage_detail WHERE quota_id = child_id)
           OR EXISTS (SELECT 1 FROM t_credit_ledger_txn WHERE quota_id = child_id)
           OR EXISTS (SELECT 1 FROM t_credit_occupancy WHERE quota_id = child_id) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '分项已有业务引用，禁止撤销';
        END IF;
        DELETE FROM t_credit_quota WHERE quota_id = child_id AND version = 0
           AND updated_by IS NULL AND updated_time = created_time AND quota_status = 'ACTIVE'
           AND used_quota = 0 AND frozen_quota = 0 AND nominal_occupied = 0 AND exposure_occupied = 0
           AND EXISTS (SELECT 1 FROM t_sys_operation_log WHERE source = 'V013'
                       AND change_summary = CONCAT('演示补录 CUST0001 流贷 #', child_id,
                           '，共享父额度 #1，限额 CNY ', total_quota, '，到期日 ', expire_date));
        IF ROW_COUNT() <> 1 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '分项已变更或无补录审计，禁止撤销';
        END IF;
        INSERT INTO t_sys_operation_log (operator, method, path, source, change_summary, status_code)
        VALUES (LEFT(USER(), 64), 'SQL', 'db/rollbacks/V013__demo_working_capital_rollback.sql',
                'V013_ROLLBACK', CONCAT('撤销未使用的 CUST0001 流贷分项 #', child_id), 200);
    END IF;
    COMMIT;
END//
DELIMITER ;
CALL _v013_rollback_working_capital();
DROP PROCEDURE _v013_rollback_working_capital;
