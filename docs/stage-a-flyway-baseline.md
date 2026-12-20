# 阶段 A · Flyway 迁移基线与接入策略

## 1. 背景与目标

`credit-quota-management-platform`（UQMS）已完成 `V001__p0_schema.sql` 与 `V002__backfill_quota_defaults.sql` 的手工「先库后码」执行，阶段 A 新增 `V003__quota_data_realm.sql` 与 `V004__lock_cure_and_index_op.sql`，后续阶段 B/C 还将引入 `V005`～`V008`。

为避免手工连跑增量脚本导致库结构漂移，本次在 `pom.xml` 引入 `flyway-core` 与 `flyway-mysql`（版本由 Spring Boot `3.2.0` 父 POM 统一托管），并在 `application.properties` 中预置基线配置，**但默认保持 `spring.flyway.enabled=false`**，确保「先库后码」阶段零启动风险。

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
- **基线对齐 `V002`**：`baseline-version=002` 将已手工执行的 `V001`、`V002` 纳入基线，`V003` 起受控执行。
- **回滚脚本命名冲突预警（启用前必处理）**：当前 `src/main/resources/db/migrations/` 内同时存放 `V001__p0_schema_rollback.sql`、`V003__quota_data_realm_rollback.sql`、`V004__lock_cure_and_index_op_rollback.sql`。由于文件名均匹配 `V<ver>__*.sql`，**直接开启 Flyway 会触发重复版本号校验失败**。在阶段 B 正式开启 `SPRING_FLYWAY_ENABLED=true` 之前，必须先将 `*_rollback.sql` 迁移至独立目录（如 `src/main/resources/db/rollbacks/`）后再启用扫描。

## 3. Railway MySQL 执行顺序（先库后码）

1. **备份数据库**：在 Railway MySQL 创建快照或通过 `mysqldump` 导出完整备份并确认可恢复。
2. **执行 `V003__quota_data_realm.sql`**：新增 `t_credit_quota.data_realm` 及索引，联合多字段与 `t_customer_info` 回填 `SIM` 并多轮双向传播父子链。
3. **跑 `V003` 零跨 `realm` 断言**：确认只读校验 SQL 返回 `cross_realm_cnt = 0`（`assertion_result = 'PASS'`），且违规明细为空集。
4. **执行 `V004__lock_cure_and_index_op.sql`**：为 `t_credit_node_lock` 增加 `cure_deadline` 及索引，为 `t_risk_monitoring_index` 增加 `compare_op` 并回填 `GT` / `LT`，核对只读校验汇总。
5. **合并并发布代码**：确认数据库断言通过后，再合并 PR 到 `main`（此时 `SPRING_FLYWAY_ENABLED` 仍为 `false`）。

## 4. 后续正式启用 Flyway 的步骤（阶段 B 初）

1. 将所有 `*_rollback.sql` 从 `src/main/resources/db/migrations/` 移至 `src/main/resources/db/rollbacks/`。
2. 在测试库与 Railway MySQL 中以 `baseline-version=004`（若 `V003`/`V004` 已手工跑完）建立 `flyway_schema_history` 基线记录。
3. 设置环境变量 `SPRING_FLYWAY_ENABLED=true`，验证应用启动时 `flyway validate` 全绿，再从 `V005` 起切换为 Flyway 受控迁移。
4. `src/main/resources/db/migration_to_optimized_schema.sql` 为历史废弃脚本，严禁执行或纳入 Flyway `locations`。
