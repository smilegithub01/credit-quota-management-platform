# 阶段 B2-1：V007 临时额度与 V008 批复版本切换迁移说明

## 1. 变更范围

本次迁移仅涉及数据库 DDL 与文档（不修改 Java、前端及 `migration_to_optimized_schema.sql`）：

- `src/main/resources/db/migrations/V007__temp_limit.sql`：为 `t_credit_quota` 幂等增加临时额度字段 `temp_limit_amt`、`temp_expire_date`、`temp_status` 与索引 `idx_quota_temp_expire (temp_status, temp_expire_date)`。
- `src/main/resources/db/rollbacks/V007__temp_limit_rollback.sql`：V007 幂等回滚脚本。
- `src/main/resources/db/migrations/V008__approval_version_cutover.sql`：为 `t_credit_approval` 幂等增加 `version_no`、`supersedes_approval_id` 与索引 `idx_approval_supersedes`、`idx_approval_cust_status_ver`，并兜底校验/回填既有 `approval_status`。
- `src/main/resources/db/rollbacks/V008__approval_version_cutover_rollback.sql`：V008 幂等回滚脚本（仅回滚新增列与索引，保留 V001 基线既有的 `approval_status` 与 `idx_approval_status`）。
- `src/main/resources/db/schema.sql`：同步空库新建表结构。

## 2. 与实库 Schema 对齐说明

1. **`supersedes_approval_id` 类型为 `BIGINT NULL`**：`t_credit_approval.approval_id` 实库主键为 `BIGINT AUTO_INCREMENT`，因此 `supersedes_approval_id` 与主键类型严格对齐为 `BIGINT NULL`。
2. **保留 `approval_status VARCHAR(32)`**：`t_credit_approval.approval_status` 在 V001 基线中已存在且类型为 `VARCHAR(32) NOT NULL DEFAULT 'ACTIVE'`，并已有索引 `idx_approval_status`。为兼容历史状态（如 `DRAFT`/`FROZEN`/`EXPIRED`/`CANCELLED`/`REPLACED`）并支持 B2 新增语义（`ACTIVE`/`SUPERSEDED`/`RUNOFF`），V008 不缩窄列宽。
3. **`version_no` 与乐观锁 `version` 区分**：`t_credit_approval.version` 仍用于乐观锁并发控制；`version_no` 表示业务批复版本号（存量默认回填为 `1`）。

## 3. Railway MySQL 先库后码执行顺序

当前应用保持 `spring.sql.init.mode=never` 与 `spring.flyway.enabled=false`，必须严格按以下顺序执行：

1. **确认前置迁移已完成**：检查 `t_approval_action` 表及 `t_credit_approval_cp` 复合索引存在，确认 `V006` 已在目标库执行。
2. **备份数据库**：在 Railway MySQL 控制台或通过 `mysqldump` 备份当前库。
3. **执行 `V007__temp_limit.sql`**：在目标库执行脚本并确认末段只读校验结果满足 `invalid_status_cnt = 0`、`negative_amt_cnt = 0`，且 `idx_quota_temp_expire` 存在。
4. **执行 `V008__approval_version_cutover.sql`**：在目标库执行脚本并确认末段只读校验结果满足 `bad_version_cnt = 0`、`empty_status_cnt = 0`、`self_supersede_cnt = 0`，存量批复 `version_no = 1` 且 `approval_status = 'ACTIVE'`。
5. **再合并/部署依赖代码**：确认 B2-1 数据库变更验收通过后，再合入 B2 后续应用代码 PR。

## 4. 回滚顺序

如需回滚，须先回滚应用代码版本，再按逆序执行：

1. `src/main/resources/db/rollbacks/V008__approval_version_cutover_rollback.sql`
2. `src/main/resources/db/rollbacks/V007__temp_limit_rollback.sql`
