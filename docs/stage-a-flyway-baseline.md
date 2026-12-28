# 数据库迁移与 Flyway 基线

[项目首页](../README.md) · [本地空库初始化](../STARTUP_GUIDE.md#1-初始化本地数据库) · [正向脚本](../src/main/resources/db/migrations/) · [回滚脚本](../src/main/resources/db/rollbacks/)

当前使用 MySQL 8.0，按**备份、迁移、校验、部署**的顺序发布。仓库已提供 V001–V011。目标库的实际进度以执行记录、表结构和校验结果为准。

| 环境 | 操作 |
| --- | --- |
| 新建本地演示库 | 按[启动指南](../STARTUP_GUIDE.md)处理 `schema.sql` 中重复的加列语句，再依次执行 V001–V011 |
| 存量库 | 先盘点已执行版本，只补缺失项。避免重放含固定主键和演示数据的基线 |
| 有真实业务数据的环境 | 单独评审样例数据和规则种子，特别是 V010、V011 的依赖与影响。不要直接套用空库导入命令 |

## 版本与验收要点

| 版本 | 变更 | 迁移后核对 |
| --- | --- | --- |
| [V001](../src/main/resources/db/migrations/V001__p0_schema.sql) | 批复、额度节点、交易流水和预检快照 | 核对 `t_credit_quota` 扩展列及 `t_precheck_snapshot` 等表 |
| [V002](../src/main/resources/db/migrations/V002__backfill_quota_defaults.sql) | 回填存量额度默认值 | 对照迁移前后行数、限额与占用差额，核实差异来源 |
| [V003](../src/main/resources/db/migrations/V003__quota_data_realm.sql) | 标记额度数据域 | 父子节点跨域计数 `cross_realm_cnt = 0` |
| [V004](../src/main/resources/db/migrations/V004__lock_cure_and_index_op.sql) | 节点锁宽限期、风险指标比较方向 | 检查 `cure_deadline` 及各指标的 `compare_op` |
| [V005](../src/main/resources/db/migrations/V005__recon_break.sql) | 日终对账差异池 | 核对 `t_recon_break` 的唯一索引 `uk_recon_file_batch_ref` 和状态索引 |
| [V006](../src/main/resources/db/migrations/V006__approval_action.sql) | 双人复核、批复条件索引 | `t_approval_action` 有 15 列，核对 `chk_approval_action_maker_checker` 及两个 CP 复合索引 |
| [V007](../src/main/resources/db/migrations/V007__temp_limit.sql) | 临时额度 | 检查 `temp_limit_amt`、`temp_expire_date`、`temp_status` 及到期索引 |
| [V008](../src/main/resources/db/migrations/V008__approval_version_cutover.sql) | 批复版本切换 | 检查 `version_no`、`supersedes_approval_id`，确认无自引用 |
| [V009](../src/main/resources/db/migrations/V009__customer_type_group.sql) | 支持集团客户 | `t_customer_info.customer_type` 的枚举包含 `GROUP` |
| [V010](../src/main/resources/db/migrations/V010__seed_demo_group_hdcg.sql) | 集团、两家成员企业与产品额度样例 | 演示额度标为 `SIM`，`polluted_story_rows = 0` |
| [V011](../src/main/resources/db/migrations/V011__control_rule_policy.sql) | 强弱控规则、共享与独享调剂策略 | 核对 `t_control_rule_policy` 中的规则分级、阈值和启用状态 |

**注意 V010 的统计影响。** `polluted_story_rows` 只检查种子额度的数据域标记。[工作台汇总](../src/main/java/com/bank/creditquota/service/DashboardService.java)读取全表，再按状态、日期和父子关系筛选。满足纳入条件的 `SIM` 顶层额度也会计入总额。

## 存量库升级

1. **确认目标和备份。** 记录数据库名、应用版本、备份时间及恢复方法。在备份副本上演练迁移，保留脚本版本与校验输出。
2. **逐版核对。** V005 在 V006–V008 之后才合入仓库。已经有临时额度、批复版本列的旧库仍可能缺少对账差异池。V010 依赖 V009，V011 声明依赖 V010。
3. **执行并验收。** 使用支持 `DELIMITER` 的 MySQL 客户端，按版本号升序补齐经确认的缺失脚本。中文种子使用 `utf8mb4`。遇到 SQL 错误或校验失败时暂停发布，检查已提交的 DDL 和数据，避免连续重试。
4. **发布并复核。** 对比升级前后的汇总范围和金额，检查登录、工作台、额度查询与预检导出。按变更范围补充[审批复核](stage-b1-approval-action.md)、[临时额度与批复切换](stage-b2-migrations.md)及[对账验收](stage-c-rollout.md)。

以下只读查询可辅助定位历史版本缺口。查询结果仅反映所列对象，完整验收仍需核对各脚本中的列、索引、约束与数据。

```sql
SELECT DATABASE() AS target_db, VERSION() AS mysql_version;

SELECT table_name, column_name, column_type
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND (table_name, column_name) IN (
    ('t_recon_break', 'break_status'),
    ('t_approval_action', 'confirmed_by'),
    ('t_credit_quota', 'temp_status'),
    ('t_credit_approval', 'version_no'),
    ('t_customer_info', 'customer_type'),
    ('t_control_rule_policy', 'control_level')
  )
ORDER BY table_name;
```

## Flyway 配置与回滚

[后端依赖](../pom.xml)包含 `flyway-core` 和 `flyway-mysql`。[应用配置](../src/main/resources/application.properties)保留以下默认值。

| 配置 | 默认值 | 含义 |
| --- | --- | --- |
| `spring.sql.init.mode` | `never` | Spring SQL 初始化器不自动执行基线 |
| `spring.flyway.enabled` | `false` | 保持手工迁移流程 |
| `spring.flyway.locations` | `classpath:db/migrations` | 只收录正向脚本，回滚脚本单独存放 |
| `spring.flyway.baseline-on-migrate` / `baseline-version` | `true` / `002` | 历史配置假设 V001、V002 已手工完成，无法据此判断目标库进度 |
| `spring.flyway.validate-on-migrate` | `true` | 预置迁移时校验配置 |

保持两个自动初始化开关关闭。[SchemaMigration](../src/main/java/com/bank/creditquota/config/SchemaMigration.java) 仍会在应用启动时尝试补建部分贷后表，不能代替版本迁移。若后续计划接入 Flyway，先在副本核对连续版本和历史记录，避免基线越过未执行的脚本。

回滚前先确认应用版本兼容性、数据依赖与备份可恢复性。V001、V003–V011 有对应回滚文件。V002 属于数据回填，恢复原值依赖迁移前备份。V009 回退枚举前须核对 `GROUP` 记录，V010 会删除样例记录，V011 会删除规则表。不要批量执行回滚目录。

**禁止执行** `src/main/resources/db/migration_to_optimized_schema.sql`，也不要将其纳入迁移目录。
