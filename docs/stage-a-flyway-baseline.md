# 阶段 A · Flyway 迁移基线与接入策略

## 1. 背景与目标

`credit-quota-management-platform`（UQMS）已完成 `V001__p0_schema.sql`、`V002__backfill_quota_defaults.sql`、`V003__quota_data_realm.sql` 与 `V004__lock_cure_and_index_op.sql` 的手工「先库后码」迁移准备，阶段 B1 新增 `V006__approval_action.sql`，后续还将引入 `V005`（对账差异池）及 `V007`/`V008`。

为避免手工连跑增量脚本导致库结构漂移，已在 `pom.xml` 引入 `flyway-core` 与 `flyway-mysql`（版本由 Spring Boot `3.2.0` 父 POM 统一托管），并在 `application.properties` 中预置基线配置，**当前默认保持 `spring.flyway.enabled=false`**，确保「先库后码」阶段零启动风险。

## 2. 配置项说明

```properties
spring.flyway.enabled=${SPRING_FLYWAY_ENABLED:false}
spring.flyway.locations=classpath:db/migrations
spring.flyway.baseline-on-migrate=true
spring.flyway.baseline-version=002
spring.flyway.baseline-description=Align existing V001 and V002 manual migrations
spring.flyway.validate-on-migrate=true
spring.flyway.ignore-migration-patterns=*:missing
spring.flyway.sql-migration-prefix=V
spring.flyway.sql-migration-separator=__
spring.flyway.sql-migration-suffixes=.sql
```

- **默认关闭**：`SPRING_FLYWAY_ENABLED` 默认 `false`，在存量库尚未建立 `flyway_schema_history` 前部署代码不会触发启动报错或自动改库。
- **基线对齐**：现阶段配置 `baseline-version=002` 对齐已手工执行的 `V001`/`V002`；后续在 Railway MySQL 完成 `V003`/`V004`/`V006` 执行并准备正式开启 Flyway 时，按实际已执行最大版本更新基线记录。
- **回滚脚本目录迁移（已完成 · 阶段 B1-1）**：原存放于 `src/main/resources/db/migrations/` 下的 `V001__p0_schema_rollback.sql`、`V003__quota_data_realm_rollback.sql`、`V004__lock_cure_and_index_op_rollback.sql` 已统一迁出至 `src/main/resources/db/rollbacks/`，新增的 `V006__approval_action_rollback.sql` 亦直接置于 `src/main/resources/db/rollbacks/`。`classpath:db/migrations` 内现已无任何 `*_rollback.sql`，彻底消除 Flyway 重复版本号校验冲突。

## 3. Railway MySQL 执行顺序（先库后码）

### 阶段 A（已完成/待确认）
1. **备份数据库**：在 Railway MySQL 创建快照或导出完整备份并确认可恢复。
2. **执行 `V003__quota_data_realm.sql`** 并确认零跨 `realm` 断言 `cross_realm_cnt = 0`（`PASS`）。
3. **执行 `V004__lock_cure_and_index_op.sql`** 并核对 `compare_op` 与 `cure_deadline` 只读校验结果。

### 阶段 B1-1（本次 PR）
1. **备份数据库**：在 Railway MySQL 创建快照或导出完整备份。
2. **执行 `src/main/resources/db/migrations/V006__approval_action.sql`**：创建 15 列 `t_approval_action`（含 4 个二级索引与 `chk_approval_action_maker_checker` 约束），并幂等补齐 `t_credit_approval_cp` 两个复合索引。
3. **执行只读校验 SQL**：确认 `t_approval_action` 共 15 列（`PASS`）、索引与 `CHECK` 约束就绪、`t_credit_approval_cp` 复合索引就绪。
4. **合并并发布代码**：校验通过后再合并 PR 到 `main`（保持 `SPRING_FLYWAY_ENABLED=false`）。

## 4. 后续正式启用 Flyway 的步骤

1. 在测试库与 Railway MySQL 确认已手工执行的最高迁移版本并建立 `flyway_schema_history` 基线记录（注意跳过未执行的 `V005` 或先补齐 `V005`）。
2. 设置环境变量 `SPRING_FLYWAY_ENABLED=true`，验证应用启动时 `flyway validate` 全绿，后续增量脚本统一由 Flyway 受控执行。
3. `src/main/resources/db/migration_to_optimized_schema.sql` 为历史废弃脚本，严禁执行或纳入 Flyway `locations`。
