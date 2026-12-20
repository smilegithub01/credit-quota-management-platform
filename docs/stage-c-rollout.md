# 阶段 C：日终差异池（V005）与稳态运维上线说明

## 1. 变更范围（C-1）

本次 C-1 变更严格限定于数据库 DDL 与文档（不修改 Java、前端及 `migration_to_optimized_schema.sql`）：

- `src/main/resources/db/migrations/V005__recon_break.sql`：幂等创建或升级 `t_recon_break` 日终对账差异池表，补齐唯一幂等索引 `uk_recon_file_batch_ref (file_date, batch_no, business_ref_no)` 与状态查询索引 `idx_recon_status_date (break_status, file_date)`，并附只读校验 SQL。
- `src/main/resources/db/rollbacks/V005__recon_break_rollback.sql`：V005 幂等回滚脚本。
- `src/main/resources/db/schema.sql`：同步空库新建表结构。

## 2. C 阶段 Railway MySQL 先库后码执行顺序

当前应用默认 `spring.sql.init.mode=never` 与 `spring.flyway.enabled=false`，执行 C 阶段上线须严格遵循：

1. **确认前置迁移状态**：确认目标库已执行 `V003`、`V004`、`V006`、`V007`、`V008`（关键表 `t_approval_action` 及 `t_credit_quota` 临时额度列、`t_credit_approval` 版本列均已就绪）。
2. **执行全库备份并留存时间戳**：在 Railway MySQL 控制台或外部备份任务完成 `mysqldump` 备份，记录备份完成时间戳与校验值。
3. **执行 `V005__recon_break.sql`**：在目标库执行脚本并核对末段只读校验结果：
   - 确认 14 个字段完整且类型匹配（`quota_id BIGINT NULL`、`business_ref_no VARCHAR(100)`、`resolved_action_id BIGINT NULL`）。
   - 确认唯一索引 `uk_recon_file_batch_ref (file_date, batch_no, business_ref_no)`（`NON_UNIQUE = 0`）与 `idx_recon_status_date (break_status, file_date)` 存在。
   - 确认 `invalid_status_cnt = 0`。
4. **Flyway 乱序提示**：由于 `V005` 补入时间晚于已合入的 `V006`–`V008`，后续如开启 Flyway 自动迁移（`spring.flyway.enabled=true`），须确保 `V005` 已手工执行并正确设置基线版本（或显式配置 `spring.flyway.out-of-order=true`）。
5. **再合并/部署 C 阶段应用代码**：确认 DB 验收通过后，再上线日终对账、差异池处置及稳态监控代码。

## 3. 核心“无预占号不入账”上线前置条件

在切换稳态严管模式（拒绝无预占号直接入账或要求全链路对账闭环）之前，须逐项确认：

1. **接口契约对齐**：上游放款/核心入账系统已全量携带幂等键与有效 `business_ref_no` / 预占流水号，且历史在途无预占号存量交易已清理或登记豁免清单。
2. **被动记账兜底可观测**：确认 B2-3 被动记账告警与 `t_credit_node_lock` 宽限期（`cure_deadline`）巡检正常运行，无未处理的异常超限挂账。
3. **日终对账干跑通过**：以只读模式连续完成至少一个完整营业日的 `system_confirmed_amt` 与 `core_amt` 对账（剔除 `excluded_pre_occupied_amt` 后），核对 `t_recon_break` 差异口径正确且重复导入同批次触发唯一键幂等而非脏增。
4. **Maker-Checker 处置链路就绪**：`OPEN` 差异通过 `t_approval_action`（`target_type = 'RECON'`）经双人复核变更为 `RESOLVED` 或 `IGNORED`，并回填 `resolved_by`、`resolved_action_id`。

## 4. 外部备份时间戳健康检查约定

为满足稳态运维可观测性，约定外部备份任务与健康检查按如下口径联动：

1. **备份产物与时间戳记录**：每日定时外部备份完成后，向运维监控/共享状态写入最近一次成功备份的 ISO-8601 UTC 时间戳（例如 `last_backup_at`）及备份文件大小/校验摘要，确保可追溯。
2. **健康检查阈值**：
   - `OK`：距最近一次成功备份 ≤ 26 小时（覆盖日终调度波动窗口）。
   - `WARN`：26 小时 < 距最近一次成功备份 ≤ 36 小时，触发运维告警并人工排查备份任务。
   - `CRITICAL`：距最近一次成功备份 > 36 小时或时间戳缺失/校验失败，阻断非紧急 DDL 变更与严管模式切换。
3. **恢复演练**：每季度至少执行一次备份抽样恢复演练（验证 `t_credit_quota`、`t_credit_ledger_txn`、`t_approval_action`、`t_recon_break` 可完整恢复且只读校验断言通过）。

## 5. 回滚说明

如需回滚 `V005`：先回滚依赖 `t_recon_break` 的应用代码版本，并确认差异池数据已归档备份后，再执行 `src/main/resources/db/rollbacks/V005__recon_break_rollback.sql`。
