-- ============================================================================
-- V010: 幂等演示集团种子数据（华东建设集团 + 2 家成员企业 + 集团/成员/产品额度）
-- 依赖: 须在 V009__customer_type_group.sql 执行成功后运行
-- 数据域隔离声明:
--   - 所有客户编号均使用 DEMO_ 前缀，created_by = 'DEMO'；
--   - 所有额度记录均显式标注 data_realm = 'SIM'；
--   - 不会污染 STORY 主账本汇总口径，默认“仅主账本”模式下自动隔离，
--     在多维查询视图切换“含演练”或客户管理筛选“集团”时可见真实演示数据。
-- 幂等性: 使用 INSERT IGNORE / WHERE NOT EXISTS，可安全重复执行。
-- 字符集: 显式指定 SET NAMES utf8mb4，避免未配置默认 utf8mb4 的客户端导入中文乱码。
-- 执行前备份提醒:
--   mysqldump -u <user> -p --default-character-set=utf8mb4 <db_name> t_customer_info t_group_relationship t_credit_quota \
--     > backup_before_v010.sql
-- ============================================================================

SET NAMES utf8mb4;

-- 1. 集团母体客户（customer_type = 'GROUP'）
INSERT INTO t_customer_info (
    customer_id, customer_name, customer_type, customer_level,
    industry_type, province, city, status, created_by
)
SELECT 'DEMO_GRP_HDCG', '华东建设集团（演练）', 'GROUP', 'AA',
       '建筑工程', '上海市', '上海市', 'NORMAL', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_customer_info WHERE customer_id = 'DEMO_GRP_HDCG'
);

-- 2. 两家成员企业客户
INSERT INTO t_customer_info (
    customer_id, customer_name, customer_type, customer_level,
    industry_type, province, city, status, created_by
)
SELECT 'DEMO_HDCG_SUB1', '华东建工一局有限公司（演练）', 'ENTERPRISE', 'AA',
       '建筑施工', '江苏省', '南京市', 'NORMAL', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_customer_info WHERE customer_id = 'DEMO_HDCG_SUB1'
);

INSERT INTO t_customer_info (
    customer_id, customer_name, customer_type, customer_level,
    industry_type, province, city, status, created_by
)
SELECT 'DEMO_HDCG_SUB2', '华东建材科技有限公司（演练）', 'ENTERPRISE', 'A',
       '建材制造', '浙江省', '杭州市', 'NORMAL', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_customer_info WHERE customer_id = 'DEMO_HDCG_SUB2'
);

-- 3. 集团成员挂靠关系（t_group_relationship）
INSERT INTO t_group_relationship (
    parent_customer_id, child_customer_id, relationship_type, control_ratio,
    relationship_desc, effective_date, status, created_by
)
SELECT 'DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'CONTROL', 100.00,
       '全资核心子公司（演练演示数据）', CURDATE(), 'ACTIVE', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_group_relationship
     WHERE parent_customer_id = 'DEMO_GRP_HDCG' AND child_customer_id = 'DEMO_HDCG_SUB1'
);

INSERT INTO t_group_relationship (
    parent_customer_id, child_customer_id, relationship_type, control_ratio,
    relationship_desc, effective_date, status, created_by
)
SELECT 'DEMO_GRP_HDCG', 'DEMO_HDCG_SUB2', 'CONTROL', 65.00,
       '控股成员企业（演练演示数据）', CURDATE(), 'ACTIVE', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_group_relationship
     WHERE parent_customer_id = 'DEMO_GRP_HDCG' AND child_customer_id = 'DEMO_HDCG_SUB2'
);

-- 4. 集团总限额（5 亿元，data_realm = 'SIM'）
INSERT INTO t_credit_quota (
    customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota,
    currency, quota_level, parent_quota_id, effective_date, expire_date,
    quota_status, data_realm, guarantee_info, quota_manager, created_by
)
SELECT 'DEMO_GRP_HDCG', 'GROUP_TOTAL', '集团综合授信限额（演练）',
       500000000.00, 0.00, 0.00,
       'CNY', 'GROUP', NULL, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 1 YEAR),
       'ACTIVE', 'SIM', '演示集团共享总限额，不计入主账本(STORY)口径', 'DEMO_MGR', 'DEMO'
WHERE NOT EXISTS (
    SELECT 1 FROM t_credit_quota
     WHERE customer_id = 'DEMO_GRP_HDCG' AND quota_type = 'GROUP_TOTAL'
);

-- 5. 成员客户层级额度（挂到集团总限额 parent_quota_id 下）
--    成员1: 限额 2.0 亿 / 已用 1.2 亿；成员2: 限额 1.5 亿 / 已用 0.9 亿
--    成员占用合计 = 2.1 亿 <= 集团总限额 5.0 亿（占用率 42.00%）
INSERT INTO t_credit_quota (
    customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota,
    currency, quota_level, parent_quota_id, effective_date, expire_date,
    quota_status, data_realm, guarantee_info, quota_manager, created_by
)
SELECT 'DEMO_HDCG_SUB1', 'COMPREHENSIVE', '成员综合授信额度（演练）',
       200000000.00, 120000000.00, 0.00,
       'CNY', 'CUSTOMER', g.quota_id, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 1 YEAR),
       'ACTIVE', 'SIM', '隶属华东建设集团（演练）', 'DEMO_MGR', 'DEMO'
  FROM t_credit_quota g
 WHERE g.customer_id = 'DEMO_GRP_HDCG' AND g.quota_type = 'GROUP_TOTAL'
   AND NOT EXISTS (
       SELECT 1 FROM t_credit_quota
        WHERE customer_id = 'DEMO_HDCG_SUB1' AND quota_type = 'COMPREHENSIVE'
   );

INSERT INTO t_credit_quota (
    customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota,
    currency, quota_level, parent_quota_id, effective_date, expire_date,
    quota_status, data_realm, guarantee_info, quota_manager, created_by
)
SELECT 'DEMO_HDCG_SUB2', 'COMPREHENSIVE', '成员综合授信额度（演练）',
       150000000.00, 90000000.00, 0.00,
       'CNY', 'CUSTOMER', g.quota_id, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 1 YEAR),
       'ACTIVE', 'SIM', '隶属华东建设集团（演练）', 'DEMO_MGR', 'DEMO'
  FROM t_credit_quota g
 WHERE g.customer_id = 'DEMO_GRP_HDCG' AND g.quota_type = 'GROUP_TOTAL'
   AND NOT EXISTS (
       SELECT 1 FROM t_credit_quota
        WHERE customer_id = 'DEMO_HDCG_SUB2' AND quota_type = 'COMPREHENSIVE'
   );

-- 6. 产品层级子额度（支撑 集团 → 成员客户 → 产品 三层展开下钻）
INSERT INTO t_credit_quota (
    customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota,
    currency, quota_level, parent_quota_id, effective_date, expire_date,
    quota_status, data_realm, guarantee_info, quota_manager, created_by
)
SELECT 'DEMO_HDCG_SUB1', 'WORKING_CAPITAL', '流动资金贷款（演练）',
       80000000.00, 50000000.00, 0.00,
       'CNY', 'PRODUCT', m.quota_id, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 1 YEAR),
       'ACTIVE', 'SIM', '成员1产品额度（演练）', 'DEMO_MGR', 'DEMO'
  FROM t_credit_quota m
 WHERE m.customer_id = 'DEMO_HDCG_SUB1' AND m.quota_type = 'COMPREHENSIVE'
   AND NOT EXISTS (
       SELECT 1 FROM t_credit_quota
        WHERE customer_id = 'DEMO_HDCG_SUB1' AND quota_type = 'WORKING_CAPITAL'
   );

INSERT INTO t_credit_quota (
    customer_id, quota_type, quota_subtype, total_quota, used_quota, frozen_quota,
    currency, quota_level, parent_quota_id, effective_date, expire_date,
    quota_status, data_realm, guarantee_info, quota_manager, created_by
)
SELECT 'DEMO_HDCG_SUB2', 'BANK_ACCEPTANCE', '银行承兑汇票（演练）',
       60000000.00, 40000000.00, 0.00,
       'CNY', 'PRODUCT', m.quota_id, CURDATE(), DATE_ADD(CURDATE(), INTERVAL 1 YEAR),
       'ACTIVE', 'SIM', '成员2产品额度（演练）', 'DEMO_MGR', 'DEMO'
  FROM t_credit_quota m
 WHERE m.customer_id = 'DEMO_HDCG_SUB2' AND m.quota_type = 'COMPREHENSIVE'
   AND NOT EXISTS (
       SELECT 1 FROM t_credit_quota
        WHERE customer_id = 'DEMO_HDCG_SUB2' AND quota_type = 'BANK_ACCEPTANCE'
   );

-- ============================================================================
-- 只读校验 SQL（执行后核对，零污染 STORY 主账本）
-- ============================================================================
-- 1) 确认集团及成员客户已落库：
SELECT customer_id, customer_name, customer_type, customer_level, status, created_by
  FROM t_customer_info
 WHERE customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2')
 ORDER BY customer_type DESC, customer_id;

-- 2) 确认集团挂靠关系：
SELECT parent_customer_id, child_customer_id, relationship_type, control_ratio, status
  FROM t_group_relationship
 WHERE parent_customer_id = 'DEMO_GRP_HDCG'
 ORDER BY child_customer_id;

-- 3) 确认额度树与 data_realm='SIM' 隔离（不污染 STORY）：
SELECT quota_id, customer_id, quota_level, quota_type, parent_quota_id,
       total_quota, used_quota, available_quota, data_realm, quota_status
  FROM t_credit_quota
 WHERE customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2')
 ORDER BY FIELD(quota_level, 'GROUP', 'CUSTOMER', 'PRODUCT'), quota_id;

-- 4) 确认 STORY 主账本未混入 DEMO_ 客户额度：
SELECT COUNT(*) AS polluted_story_rows
  FROM t_credit_quota
 WHERE customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2')
   AND data_realm = 'STORY';
