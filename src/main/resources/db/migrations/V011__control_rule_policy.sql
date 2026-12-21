-- ============================================================================
-- V011: 强弱控规则分级策略与共享/独享调剂标识表（额度管理中心融合 · 轨道 1）
-- 依赖: 须在 V010__seed_demo_group_hdcg.sql 执行成功后运行
-- 字符集: 显式指定 SET NAMES utf8mb4，避免客户端默认字符集导入中文乱码。
-- 幂等性: 使用 CREATE TABLE IF NOT EXISTS 与 WHERE NOT EXISTS / INSERT IGNORE。
-- 执行前备份提醒:
--   mysqldump -u <user> -p --default-character-set=utf8mb4 <db_name> \
--     > backup_before_v011.sql
-- ============================================================================

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS t_control_rule_policy (
    rule_code        VARCHAR(64)    NOT NULL COMMENT '规则编码（唯一主键）',
    rule_name        VARCHAR(128)   NOT NULL COMMENT '规则名称',
    category         VARCHAR(32)    NOT NULL COMMENT '分类: LIMIT_CHECK/ALERT_THRESHOLD/LIFECYCLE/RECON/SHARE_MODE',
    control_level    VARCHAR(24)    NOT NULL DEFAULT 'HARD_BLOCK' COMMENT '控制分级: HARD_BLOCK(刚性拦截)/SOFT_WARN(柔性提示)/WHITELIST(白名单)',
    threshold_value  DECIMAL(20, 4) NULL     COMMENT '阈值（百分比/天数/分钟/金额）',
    threshold_unit   VARCHAR(16)    NULL     COMMENT '阈值单位: PCT/DAYS/MINUTES/AMOUNT',
    share_mode       VARCHAR(16)    NULL     COMMENT '共享/独享调剂标识: SHARED/EXCLUSIVE',
    requires_review  TINYINT(1)     NOT NULL DEFAULT 1 COMMENT '变更是否须走 Maker-Checker 复核(1=是,0=否)',
    enabled          TINYINT(1)     NOT NULL DEFAULT 1 COMMENT '是否启用(1=是,0=否)',
    description      VARCHAR(255)   NULL     COMMENT '规则说明',
    updated_by       VARCHAR(64)    NULL     COMMENT '最后更新人',
    created_time     DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_time     DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (rule_code),
    KEY idx_rule_policy_category (category),
    KEY idx_rule_policy_level (control_level)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='强弱控规则分级与共享独享调剂策略表';

-- 幂等初始化默认强弱控策略种子
INSERT IGNORE INTO t_control_rule_policy (
    rule_code, rule_name, category, control_level,
    threshold_value, threshold_unit, share_mode, requires_review, enabled, description, updated_by
) VALUES
('CUSTOMER_LIMIT_CAP', '客户限额上限拦截', 'LIMIT_CHECK', 'HARD_BLOCK',
 NULL, NULL, NULL, 1, 1, '授信设立/调增时校验客户限额 - 已占 - 审批预留 - 冻结', 'SYSTEM'),
('GROUP_SHARED_LIMIT_CAP', '集团共享上限拦截', 'LIMIT_CHECK', 'HARD_BLOCK',
 NULL, NULL, 'SHARED', 1, 1, '成员占用合计不得超过集团共享总限额', 'SYSTEM'),
('EXPOSURE_OVER_LIMIT', '敞口超限预警', 'ALERT_THRESHOLD', 'HARD_BLOCK',
 100.0000, 'PCT', NULL, 1, 1, '已用敞口超过核定限额触发重点超限预警', 'SYSTEM'),
('USAGE_RATE_WARN', '授信使用率预警', 'ALERT_THRESHOLD', 'SOFT_WARN',
 80.0000, 'PCT', NULL, 0, 1, '使用率达到 80% 时触发柔性提示预警', 'SYSTEM'),
('USAGE_RATE_CRITICAL', '授信使用率重点预警', 'ALERT_THRESHOLD', 'SOFT_WARN',
 90.0000, 'PCT', NULL, 0, 1, '使用率达到 90% 时升级为重点关注预警', 'SYSTEM'),
('EXPIRING_SOON_DAYS', '临近到期提醒', 'ALERT_THRESHOLD', 'SOFT_WARN',
 30.0000, 'DAYS', NULL, 0, 1, '到期前 30 天内触发临近到期预警', 'SYSTEM'),
('PRE_OCCUPY_TIMEOUT_MIN', '用信预占超时预警', 'ALERT_THRESHOLD', 'SOFT_WARN',
 30.0000, 'MINUTES', NULL, 0, 1, '预占超过 30 分钟未确认回执触发超时预警', 'SYSTEM'),
('SHARE_MODE_ADJUST', '共享/独享分项调剂', 'SHARE_MODE', 'HARD_BLOCK',
 NULL, NULL, 'EXCLUSIVE', 1, 1, '仅独享分项允许调剂，不得调出已用或在途金额', 'SYSTEM'),
('RECON_BREAK_LOCK', '日终差错自动锁定', 'RECON', 'HARD_BLOCK',
 NULL, NULL, NULL, 1, 1, '日终对账出现差异时自动加 RECON_BREAK 锁，须人工勾对复核解锁', 'SYSTEM'),
('WHITELIST_TEMP_BYPASS', '白名单临时豁免策略', 'LIMIT_CHECK', 'WHITELIST',
 NULL, NULL, NULL, 1, 0, '仅限审批复核通过的白名单业务，默认关闭且必须走 Maker-Checker 复核', 'SYSTEM');

-- ============================================================================
-- 只读校验 SQL（执行后核对）
-- ============================================================================
SELECT rule_code, rule_name, category, control_level,
       threshold_value, threshold_unit, share_mode, requires_review, enabled
  FROM t_control_rule_policy
 ORDER BY category, rule_code;

SELECT control_level, COUNT(*) AS rule_count
  FROM t_control_rule_policy
 GROUP BY control_level
 ORDER BY control_level;
