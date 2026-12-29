SET NAMES utf8mb4;
-- 仅显式演示补录。独立会话中设置 @uqms_demo_write = 1 和 @uqms_working_capital_limit（元）。
-- 不推断批复，不改父行。子项沿用父行账本、币种与到期日，按共享上限校验。
DROP PROCEDURE IF EXISTS _v013_demo_working_capital;
DELIMITER //
CREATE PROCEDURE _v013_demo_working_capital()
SQL SECURITY INVOKER
seed: BEGIN
    DECLARE parent_limit DECIMAL(18,2);
    DECLARE child_limit DECIMAL(18,2);
    DECLARE parent_expiry DATE;
    DECLARE child_id BIGINT;
    DECLARE actor VARCHAR(64) DEFAULT LEFT(USER(), 64);
    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;
    IF COALESCE(@uqms_demo_write, 0) <> 1 THEN LEAVE seed; END IF;
    SET child_limit = @uqms_working_capital_limit;
    START TRANSACTION;
    SELECT total_quota, expire_date INTO parent_limit, parent_expiry
      FROM t_credit_quota
     WHERE quota_id = 1 AND customer_id = 'CUST0001'
       AND quota_level = 'CUSTOMER' AND quota_type = 'CREDIT_LINE'
       AND currency = 'CNY' AND data_realm = 'STORY' AND quota_status = 'ACTIVE'
       AND CURRENT_DATE BETWEEN effective_date AND expire_date
       FOR UPDATE;
    IF parent_limit IS NULL OR child_limit IS NULL OR child_limit <= 0 OR child_limit > parent_limit THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '缺少有效综合授信或演示分项限额无效';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM t_credit_quota
         WHERE customer_id = 'CUST0001'
           AND (TRIM(quota_type) IN ('WORKING_CAPITAL','流贷','流动资金','流动资金贷款','流动资金贷款额度')
             OR TRIM(product_code) IN ('WORKING_CAPITAL','流贷','流动资金','流动资金贷款','流动资金贷款额度'))
    ) THEN
        INSERT INTO t_credit_quota
            (customer_id, quota_type, product_code, quota_level, parent_quota_id, node_code,
             total_quota, exposure_limit_amt, available_exposure, currency, data_realm,
             effective_date, expire_date, quota_status, created_by)
        VALUES ('CUST0001', 'WORKING_CAPITAL', 'WORKING_CAPITAL', 'PRODUCT', 1, 'V013_CUST0001_WC',
                child_limit, child_limit, child_limit, 'CNY', 'STORY', CURRENT_DATE, parent_expiry, 'ACTIVE', actor);
        SET child_id = LAST_INSERT_ID();
        INSERT INTO t_sys_operation_log (operator, method, path, source, change_summary, status_code)
        VALUES (actor, 'SQL', 'db/migrations/V013__demo_working_capital.sql', 'V013',
                CONCAT('演示补录 CUST0001 流贷 #', child_id, '，共享父额度 #1，限额 CNY ', child_limit,
                       '，到期日 ', parent_expiry), 200);
    END IF;
    COMMIT;
END//
DELIMITER ;
CALL _v013_demo_working_capital();
DROP PROCEDURE _v013_demo_working_capital;
