# UQMS 数据自洽修复与单源口径定版规范

> 版本：`v1.0`（2026-12-22 定版）
> 原则：**先落设计文档，再改代码；做出来的功能就是要对的，不对的宁可空着。**
> 本批范围：仅改 `docs/` 与 `src/`（轨道 A，不涉及 `frontend/`）。

## 1. 核心业务原则：数据不区分演示，功能才区分

- **一套账原则**：数据层面不再区分“主账本（`STORY`）”与“演练数据（`SIM`/`DEMO_`）”；目标态逐步取消「含演练」开关、数据隔离过滤与双口径副注。
- **功能区分清单**：越界或演示辅助入口属于**功能区分**，前端必须显式标注 `demo-only`（数据本身不打演示标记，造出的数据进入同一套账并留审计）：
  - 新建额度
  - 新增客户
  - 发起流程
  - 规则配置
  - 数据导出
  - 演示造数 / 重置入口（`/api/v1/demo/generate`、`/api/v1/demo/reset`）

## 2. 术语表五词公式与恒等式（全站唯一后端单源）

全站所有页面（工作台、台账、客户详情、集团汇总、预检、`AiFactsBuilder`）必须统一使用后端 `QuotaBalanceCalculator` 输出的五词口径，**前端不自行推导**：

| 术语 | 字段/公式 | 说明 |
| --- | --- | --- |
| 名义金额 | `nominalOccupied` | 业务合同金额（外币折人民币）；未回填四元账本时回退 `usedQuota` |
| 低风险缓释 | `mitigantDeducted` | 保证金、存单、国债等可直接抵扣金额；一般押品不抵扣，仅作备注/CP 状态 |
| 占用（敞口占用） | `exposureOccupied = nominalOccupied - mitigantDeducted` | 批复、单一、集团三层同额扣减；不做 CCF 折算；保证金行示例：`30M - 1M = 29M` |
| 冻结占用 | `frozenOccupied = frozenQuota` | 被冻结/预占锁定、不可新用的占用部分，单独列示 |
| 可用 | `available = max(0, limit - exposureOccupied - frozenOccupied)` | **冻结或到期额度（`FROZEN`/`EXPIRED`/`DISABLED`/`CANCELLED` 或 `expireDate < today`）可用额计为 `0`**，其理论剩余额单独计入 `frozenOrExpiredUnavailable`，不得混入可用总额 |
| 占用率 | `utilizationRate = exposureOccupied / limit × 100%` | 保留 2 位小数；`limit <= 0` 时返回 `0.00` |

**恒等式**（对有效/正常额度逐行、逐层成立）：

```text
限额 (limit) = 占用 (exposureOccupied) + 冻结占用 (frozenOccupied) + 可用 (available)
```

对于已冻结/已到期/已停用/已作废额度：

```text
可用 (available) = 0
冻结/到期不可用 (frozenOrExpiredUnavailable) = max(0, limit - exposureOccupied - frozenOccupied)
```

## 3. 六级额度映射与汇总去重规则

同表 `t_credit_quota` 通过 `parent_quota_id` 自引用：

- **L1 集团总限额**：集团层上限
- **L2 集团分项**：集团层品种子限额
- **L3 客户总限额**：单一客户层上限（独立客户直接作为顶层）
- **L4 客户分项**：单一客户层品种子限额
- **批复层**：一份批复对应一个客户的一组分项额度；业务占用同时扣批复剩余、L4/L3、L2/L1。批复剩余额度 = 批复金额 − 该批复下业务占用之和
- **L5 产品限额**：品种分项在产品维度的细化
- **L6 单笔子限额**：单笔业务上限

**汇总去重原则**：
- 工作台与全行概览**只汇总同层级顶层记录**（`parent_quota_id IS NULL` 或父节点不在当前汇总集合中，即 L1 集团总 + L3 独立客户总），严禁父子层级重复计入。
- 下钻树中每层 `已用 = 下层之和`，占用率分母 = 本层限额。

## 4. 写入审计要求

所有写入（演示造数、种子导入、接口同步、人工新增、额度调账）必须留审计记录（操作人、时间、来源入口、变更摘要），页面或只读接口可查：
- `GET /api/v1/dashboard/meta`（已登录全角色可读）
- `GET /api/v1/ops/data-version`（运维可读）

上述接口返回真实 `dataVersion`、`generatedAt`、`demoWriteEnabled`、`lastWriteAuditTime`、`lastWriteAuditSource`；拿不到的字段一律返回 `null`，绝不编造。

## 5. P0-1 数据漂移排查取证结论

经全仓库扫描定时任务、启动初始化、造数接口与鉴权过滤器，证据如下：

1. **定时任务（不会新增额度总额或造客户）**：
   - `ScheduledTasks.java:52`：`releaseExpiredPreOccupies()` 每小时释放超时预占（仅减少 `frozen_quota`）
   - `ScheduledTasks.java:82`：`dailyPatrol()` 每日 `01:30` 巡检到期状态、风险指标与使用率预警
   - `LockCureEscalationJob.java:53`：`scheduledEscalate()` 每日 `02:00` 升级超期宽限期锁为 `ALL_OUTFLOW`
   - `TempLimitService.java:193`：`scheduledExpireScan()` 每日 `00:15` 扫描内存临时额度到期
2. **启动初始化（不会造业务额度/客户）**：
   - `SchemaMigration.java:17`：仅 `CREATE TABLE IF NOT EXISTS`（贷后 6 表）
   - `DataInitializer.java:23`：仅确保 5 个基础角色，且仅在显式配置 `UQMS_ADMIN_INIT_PASSWORD` 时建 `admin`
3. **高危默认开放写入口（已发现并在本批关闭）**：
   - `DemoController.java:54-56`（`POST /api/v1/demo/generate`）与 `DemoController.java:60-62`（`POST /api/v1/demo/reset`）此前**无开关保护、无显式确认参数、无 ADMIN 角色限制**（仅靠 `AuthFilter.java:78-84` 拦 `VIEWER`）。
   - 调用后会由 `DemoDataService.java:240` **服务端自行签发 `demo-bot` 的 `ADMIN` JWT** 执行真实写入；其中 `FULL_CHAIN`（`DemoDataService.java:520-638`）单次新建 50M + 30M + 10M = `+90M` 额度并逐层占额，`DISTRIBUTE`（`DemoDataService.java:668-727`）按 `amount × 3` 新建 `DEMO_GRP_*` 集团额度。
   - **治理措施**：已增加 **Fail-Closed 开关 `app.demo-write.enabled`（默认 `false`）** + **显式确认参数 `confirm=true`**，关闭时返回 HTTP `403`，未显式确认返回 HTTP `400`。

> 注：若线上生产在开关关闭后仍出现 10 分钟内数据变化，请结合 `GET /api/v1/ops/data-version` 与 `t_sys_operation_log` / `t_quota_usage_detail` 排查是否有外部客户端直接调用业务写接口或手工修改数据库。

## 6. P0-2 主数据跨页不一致核查与待确认 SQL 草案

在仓库源码与迁移 SQL 中全文检索 `GRP0001`、`CUST0003`、`CONTRAST001`、`CUT22`、`华东控股`、`长江航运`、`北方重工`、`中原能源`、`胡雪岩`、`南方医药`：
- 源码/迁移中**仅存在 `CUST0003` = `中原能源投资有限公司`**（`src/main/resources/db/schema.sql:399`）。
- 其余编号与名称均**不在仓库代码或迁移 SQL 中**，判定为线上数据库存量脏数据/多轮历史导入所致，**代码层严禁猜测性硬编码改写**。

### 只读排查 SQL（先在线上库执行取证）

```sql
SELECT customer_id, customer_name, customer_type, status, created_by, created_time, updated_time
  FROM t_customer_info
 WHERE customer_id IN ('GRP0001', 'CUST0003', 'CONTRAST001', 'CUT22', 'CUST0014')
    OR customer_name LIKE '%华东控股%'
    OR customer_name LIKE '%长江航运%'
    OR customer_name LIKE '%北方重工%'
    OR customer_name LIKE '%中原能源%'
    OR customer_name LIKE '%胡雪岩%'
    OR customer_name LIKE '%南方医药%';

SELECT parent_customer_id, child_customer_id, relationship_type, status, created_by, created_time
  FROM t_group_relationship
 WHERE parent_customer_id IN ('GRP0001', 'CONTRAST001', 'CUT22', 'CUST0014', 'CUST0003')
    OR child_customer_id IN ('GRP0001', 'CONTRAST001', 'CUT22', 'CUST0014', 'CUST0003');

SELECT quota_id, customer_id, quota_level, parent_quota_id, quota_type,
       total_quota, used_quota, frozen_quota, quota_status, data_realm, updated_time
  FROM t_credit_quota
 WHERE customer_id IN ('GRP0001', 'CUST0003', 'CONTRAST001', 'CUT22', 'CUST0014')
 ORDER BY customer_id, quota_level, quota_id;
```

### 待人工确认后的清洗 SQL 草案（默认注释，严禁自动执行）

```sql
-- 1) 备份后再执行：
--    mysqldump ... t_customer_info t_group_relationship t_credit_quota > backup_before_p02_clean.sql
-- 2) 根据只读查询结果确认权威 customer_name 与归属后，再解开对应语句执行：
-- UPDATE t_customer_info SET customer_name = '<确认后的权威名称>' WHERE customer_id = 'GRP0001';
-- UPDATE t_customer_info SET customer_name = '中原能源投资有限公司' WHERE customer_id = 'CUST0003';
-- UPDATE t_group_relationship SET status = 'INACTIVE' WHERE id IN (<确认错挂的关系ID>);
```


## 8. Batch 2 补充定版：预警单源口径与取消双口径过滤

### 8.1 存量预警唯一口径（`WarningCountService`）
- **存量预警（`activeCount`）**：`t_risk_warning.warning_status IN ('UNHANDLED', 'HANDLING')`。
- **互斥状态桶（`statusCounts`）**：`UNHANDLED`、`HANDLING`、`HANDLED`、`IGNORED`、`OTHER`，严格满足 `SUM(statusCounts) == total`。
- **四处同源同数**：工作台卡片（`/api/v1/dashboard/summary` -> `unhandledWarnings`）、待办区、预警页列表/摘要（`GET /api/v1/risk-warnings/summary` -> `activeCount` 与 `activeWarnings`）、AI Facts（`warning_count`）均通过 `WarningCountService` 同源产出。
- **预占超时预警（`holdTimeoutAlerts`）**：基于 `CreditOccupancyMapper.selectExpiredPreOccupies(deadline)` 实时聚合（阈值取 `PRE_OCCUPY_TIMEOUT_MIN`，默认 30 分钟）；无超时记录时诚实返回空列表 `[]` 与 `0`。

### 8.2 单一套账与 `includeDemo` 参数兼容说明
- `DataViewService` / `DataViewController` 与 `FusionCreditCenterService` / `FusionCreditCenterController` 已移除按 `SIM` / `DEMO_` 过滤的双口径逻辑，内部统一查询全量同一套账（`dataRealmScope = "SINGLE_LEDGER"`）。
- 为保证旧前端请求平滑兼容，`includeDemo` 仍保留为可选 `@RequestParam(required = false, defaultValue = "true")`，但不再产生数据隔离分支。
- P0-2 历史脏客户编号/名称（如 `GRP0001` / `CUST0003` / `CONTRAST001`）禁止在代码中硬编码改写，仍须先在生产库执行第 6 节只读排查 SQL 并经人工确认后清理。
