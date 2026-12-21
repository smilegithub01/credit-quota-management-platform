-- ============================================================================
-- V010 回滚脚本: 清理华东建设集团（演练）种子数据
-- 放置位置: db/rollbacks/（严禁放入 db/migrations/）
-- 仅删除 created_by = 'DEMO' 且命中本次种子 ID 的记录，不影响任何主账本数据。
-- ============================================================================

-- 1. 按 产品 -> 成员 -> 集团 顺序清理演练额度
DELETE FROM t_credit_quota
 WHERE created_by = 'DEMO'
   AND data_realm = 'SIM'
   AND quota_level = 'PRODUCT'
   AND customer_id IN ('DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2');

DELETE FROM t_credit_quota
 WHERE created_by = 'DEMO'
   AND data_realm = 'SIM'
   AND quota_level = 'CUSTOMER'
   AND customer_id IN ('DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2');

DELETE FROM t_credit_quota
 WHERE created_by = 'DEMO'
   AND data_realm = 'SIM'
   AND quota_level = 'GROUP'
   AND customer_id = 'DEMO_GRP_HDCG';

-- 2. 清理集团关系
DELETE FROM t_group_relationship
 WHERE created_by = 'DEMO'
   AND parent_customer_id = 'DEMO_GRP_HDCG'
   AND child_customer_id IN ('DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2');

-- 3. 清理演练客户
DELETE FROM t_customer_info
 WHERE created_by = 'DEMO'
   AND customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2');

-- 4. 回滚后只读校验（全部应为 0）
SELECT 't_customer_info' AS tbl, COUNT(*) AS remaining
  FROM t_customer_info
 WHERE customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2')
UNION ALL
SELECT 't_group_relationship', COUNT(*)
  FROM t_group_relationship
 WHERE parent_customer_id = 'DEMO_GRP_HDCG'
UNION ALL
SELECT 't_credit_quota', COUNT(*)
  FROM t_credit_quota
 WHERE customer_id IN ('DEMO_GRP_HDCG', 'DEMO_HDCG_SUB1', 'DEMO_HDCG_SUB2');
