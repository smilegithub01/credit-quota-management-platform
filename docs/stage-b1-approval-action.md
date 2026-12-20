# 阶段 B1 · `t_approval_action` Maker-Checker 复核契约与 DDL 说明

## 1. 背景与定位

`V006__approval_action.sql` 为阶段 B1 防穿仓闭环建立统一的 **Maker-Checker 双人复核** 持久化表 `t_approval_action`，并为 `t_credit_approval_cp` 补齐按批复/额度与类别/状态查询的复合索引，支撑 `CpGateService` 硬阻断校验与 `WAIVE`/`UNLOCK` 复核（验收用例 **TC-C1 / TC-C2**）。

## 2. 表结构：`t_approval_action`（15 列）

| 列名 | 类型 | 约束/默认 | 说明 |
|---|---|---|---|
| `action_id` | `BIGINT` | `AUTO_INCREMENT PK` | 复核动作 ID |
| `target_type` | `VARCHAR(32)` | `NOT NULL` | `CP` / `LOCK` / `QUOTA` / `TEMP_LIMIT` / `RECON` / `APPROVAL` |
| `target_id` | `VARCHAR(64)` | `NOT NULL` | 目标对象 ID |
| `action` | `VARCHAR(32)` | `NOT NULL` | 动作类型（如 `WAIVE` / `SATISFY` / `UNLOCK` / `TEMP_LIMIT_ADD` / `RECON_CLEAR` / `CUTOVER`） |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'PENDING'` | `PENDING` / `APPROVED` / `REJECTED` / `CANCELLED` / `EXPIRED` |
| `expected_version` | `INT` | `NOT NULL DEFAULT 0` | 提交时目标对象乐观锁版本号 |
| `before_state` | `TEXT` | `NULL` | 变更前状态快照（兼容 MySQL 5.7/8.0） |
| `after_state` | `TEXT` | `NULL` | 变更后状态快照 |
| `payload_json` | `TEXT` | `NULL` | 动作参数载荷 JSON |
| `evidence_ref` | `VARCHAR(255)` | `NULL` | 佐证材料引用/附件索引 |
| `reason` | `VARCHAR(1000)` | `NOT NULL` | 申请/复核原因说明 |
| `requested_by` | `VARCHAR(64)` | `NOT NULL` | 经办人（Maker）账号 |
| `confirmed_by` | `VARCHAR(64)` | `NULL` | 复核人（Checker）账号 |
| `requested_time` | `TIMESTAMP` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | 提交时间 |
| `confirmed_time` | `TIMESTAMP` | `NULL` | 复核完成时间 |

### 索引与防自审约束
- `idx_aa_target_status (target_type, target_id, status)`
- `idx_aa_status_req_time (status, requested_time)`
- `idx_aa_requested_by (requested_by)`
- `idx_aa_confirmed_by (confirmed_by)`
- `CONSTRAINT chk_approval_action_maker_checker CHECK (requested_by <> confirmed_by)`：
  - **MySQL ≥ 8.0.16** 强制生效；`PENDING` 阶段 `confirmed_by IS NULL`，SQL 三值逻辑判定为 `UNKNOWN`，允许正常插入。
  - **MySQL 5.7** 会解析但忽略 `CHECK`，因此**应用层仍必须双重校验防自审与 Checker 角色权限**。

## 3. `t_credit_approval_cp` 新增复合索引

实库类别列名为 `cp_category`（无 `cp_stage`），本次幂等补齐：
- `idx_cp_approval_cat_status (approval_id, cp_category, cp_status)`：支撑批复级（`quota_id IS NULL`）CP 门禁扫描。
- `idx_cp_quota_cat_status (quota_id, cp_category, cp_status)`：支撑单笔额度级 CP 门禁扫描。

## 4. Railway MySQL 执行顺序（先库后码）

1. 先创建 Railway MySQL 快照或完整备份。
2. 执行 `src/main/resources/db/migrations/V006__approval_action.sql`。
3. 核对文末 4 条只读校验 SQL：`column_cnt = 15 (PASS)`、4 个二级索引、`chk_approval_action_maker_checker` 约束及 `t_credit_approval_cp` 两个新复合索引均已就绪。
4. 校验通过后再合并本 PR 到 `main`（此时 `SPRING_FLYWAY_ENABLED` 仍维持 `false`）。
5. 如需回滚，在确认应用未引用 `t_approval_action` 后执行 `src/main/resources/db/rollbacks/V006__approval_action_rollback.sql`。
