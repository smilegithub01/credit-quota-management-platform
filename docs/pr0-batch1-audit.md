# PR-0 只读源码盘点报告（第一批改造基线）

- **盘点分支**：`docs/pr0-batch1-audit`（基于 `origin/main` @ `d4adf08`，含 PR #28 / #29 / #30）
- **变更范围**：仅新增本文档；**零业务代码、配置、SQL、前端文件改动，零 DB 写入/迁移**
- **核实原则**：所有结论均附仓库真实路径与行号；仓库无法证明的线上环境项均明确标注 **「需线上控制台确认」**

---

## 1. Java 根包名、目录树与精确依赖版本

- **根包名**：`com.bank.creditquota`（入口：`src/main/java/com/bank/creditquota/CreditQuotaManagementApplication.java`）
- **Java 编译目标版本**：`17`（`pom.xml:17`，`Dockerfile:3,31` 均使用 `eclipse-temurin:17`）
- **`pom.xml` 核心依赖精确版本**：
  - `spring-boot-starter-parent`：`3.2.0`（`pom.xml:8`）
  - `mybatis-spring-boot-starter`：`3.0.3`（`pom.xml:18,28`）
  - `redisson-spring-boot-starter`：`3.24.3`（`pom.xml:66`）
  - `mysql-connector-j`：由 Spring Boot 3.2.0 BOM 托管（`pom.xml:31-34`，`scope=runtime`）
  - 其他 Spring Boot Starter：`web`、`validation`、`cache`、`actuator`、`data-redis`、`test` 及 `lombok`（`optional=true`）
- **主要目录结构**：
  - 后端：`src/main/java/com/bank/creditquota/{common,config,controller,dto,entity,mapper,report,repository,service,service/impl}`
  - 资源：`src/main/resources/{application.properties,db/,mapper/}`（27 个 MyBatis XML）
  - 测试：`src/test/java/com/bank/creditquota/{common,service}`（共 16 个测试类）
  - 前端：`frontend/src/{api,components,components/ai,i18n,router,store,styles,utils,views}` 及 `frontend/tests/`

---

## 2. MySQL 版本线索

- 仓库中 `pom.xml`、`Dockerfile`、`application.properties` **均未锁定或声明 MySQL 服务端版本号**（仅 `mysql-connector-j` 驱动，且 `schema.sql:112` 使用 `GENERATED ALWAYS AS (...) STORED` 生成列，要求 MySQL 5.7+ 或 8.0+）。
- **Railway 线上 MySQL 精确小版本与实际环境变量取值（`SPRING_DATASOURCE_URL`、`SPRING_SQL_INIT_MODE`、`APP_AUTH_ENABLED` 等）**：**需线上控制台确认**。

---

## 3. SQL 脚本用途差异与 `schema.sql` 种子数据清单

### 三个脚本对比
| 文件 | 实际用途与关键差异 |
| --- | --- |
| `src/main/resources/db/schema.sql`（598 行） | **当前主基线脚本**（`application.properties:12` 引用）。包含 12 张核心表 + 4 张系统管理表 + 6 张贷后管理表（共 22 张）；`t_credit_quota.available_quota` 为**生成列** `total_quota - used_quota`（第 112 行，**未减 `frozen_quota`**）；`t_quota_usage_detail.transaction_type` 为 `VARCHAR(32)`（第 172、342 行）。末尾第 331–342 行含兼容旧库的 `ALTER TABLE` 语句。 |
| `src/main/resources/db/schema_optimized.sql` | 早期「手动维护 `available_quota`」变体设计，仅含 12 张核心表（无系统管理/贷后表）。`available_quota` 为普通列 `DECIMAL(18,2) DEFAULT 0.00`（第 112 行，口径为 `total - used - frozen`）；`transaction_type` 仍为 `ENUM`（第 172 行）。**未被 `application.properties` 引用**。 |
| `src/main/resources/db/migration_to_optimized_schema.sql` | 配合 `schema_optimized.sql` 的一次性手工迁移脚本，含 `ALTER TABLE ... MODIFY COLUMN available_quota`、存储过程 `UpdateAvailableQuota` / `RefreshAllAvailableQuota` 等。**注意**：其中第 36 行把 `transaction_type` 改回 `ENUM`，与主线 `schema.sql`（`VARCHAR(32)`）**直接冲突**，切勿在线上误执行。 |

> 另注：运行时幂等补表由 `SchemaMigration.java`（`Order(1)`）负责，目前仅覆盖 6 张贷后管理表（`CREATE TABLE IF NOT EXISTS`），不修改核心额度表。

### `schema.sql` 所有 `INSERT` 种子数据统计（合计 48 行 / 7 张表）
| 表名 | 插入行号 | 条数 | 说明 |
| --- | --- | --- | --- |
| `t_sys_param_config` | 308, 317, 325 | **15**（6 + 5 + 4） | 风控参数 6 条、额度类型 5 条、客户等级 4 条 |
| `t_customer_info` | 347 | **6** | `CUST0001`–`CUST0006` |
| `t_credit_quota` | 356 | **8** | `quota_id` 1–8 |
| `t_risk_monitoring_index` | 367 | **6** | 风险指标样例 |
| `t_risk_warning` | 376 | **4** | 风险预警样例 |
| `t_approval_process` | 383 | **3** | 审批流程样例 |
| `t_approval_node` | 389 | **6** | 审批节点样例 |

（注：系统角色与默认管理员账号由 `DataInitializer.java` 启动时幂等写入 `t_sys_role` / `t_sys_user`。）

---

## 4. 核心表 DDL 与业务口径

1. **`t_credit_quota`**（`schema.sql:105-132`）
   - 主键：`quota_id BIGINT AUTO_INCREMENT PRIMARY KEY`；唯一键：`uk_customer_quota_type (customer_id, quota_type)`。
   - **金额单位**：**元**（`DECIMAL(18,2)`，种子数据如 `80000000.00` = 8,000 万元；`frontend/tests/quotaCalc.test.mjs:20` 亦明确 `1e8 // 1 亿（元）`）。
   - **`used_quota` / `frozen_quota` / `available_quota` 口径冲突**：
     - `schema.sql:112`：`available_quota` 为生成列 `total_quota - used_quota`（**未扣除 `frozen_quota`**）；
     - `CreditQuotaMapper.xml:123-138`：`adjustUsedQuota`、`adjustFrozenQuota` 注释确认 `available_quota` 为生成列，仅更新 `used_quota` 或 `frozen_quota`；但同文件第 107–121 行 `updateAvailableQuota` / `updateUsedQuota` 仍试图直接 `SET available_quota = ...`（在生成列上会报 MySQL 3105 错误）；
     - `UnifiedCreditServiceImpl.java:442-449` 与 `MaintenanceService.java:89-92` 在 Java 内存计算 `availableQuota` 后调 `updateById`（而 `CreditQuotaMapper.xml` 的 `updateById` 未更新 `available_quota`）。
   - **`expire_date` 语义**：`DATE NOT NULL`，Java 端 `checkValidity`（`UnifiedCreditServiceImpl.java:1983-1989`）及 `MaintenanceService.expireOverdueQuotas`（第 48–50 行）以 `isBefore(LocalDateTime.now())` 判定过期。
   - **`quota_status` / `quota_level`**：`ENUM('ACTIVE','INACTIVE','FROZEN','EXPIRED')` / `ENUM('GROUP','CUSTOMER','PRODUCT')`。

2. **`t_quota_usage_detail`**（`schema.sql:167-191, 338-342, 448`）
   - 主键：`detail_id BIGINT AUTO_INCREMENT PRIMARY KEY`；`transaction_type VARCHAR(32) NOT NULL`；含 `business_system`、`business_ref_no` 索引（**无唯一约束**，仅普通索引 `idx_business_ref (business_ref_no, transaction_type)`）。
   - **全仓 UPDATE / DELETE 核查结论（关键）**：
     - **Mapper 层存在写改删方法**：`QuotaUsageDetailMapper.xml` 定义了 `updateById`（第 44–89 行）、`deleteById`（第 91–93 行）、`updateTransactionTime`（第 147–151 行）、`deleteByCreatedBy`（第 190–192 行）。
     - **实际业务调用点**：
       - **核心业务路径只追加（INSERT）**：`UnifiedCreditServiceImpl`、`MaintenanceService` 仅调用 `insert` 与 `select*`；
       - **演示数据模块存在 UPDATE / DELETE**：`DemoDataService.java:469` 调用 `deleteByCreatedBy(DEMO_CREATED_BY)` 重置演示流水；`DemoDataService.java:779` 调用 `updateTransactionTime(...)` 回填历史趋势时间。
     - **对 P0 的决策影响**：`t_quota_usage_detail` 在现状下**不是严格不可变（immutable）流水表**，且缺少 `business_ref_no + transaction_type` 唯一索引（高并发下存在双写风险）。建议拍板：**若要保留 Demo 重置与时间回填能力，P0 应新建只追加的 `t_credit_ledger_txn` 表（含幂等唯一键）**，或明确将 `DemoDataService` 隔离后禁止生产调用 `updateById`/`deleteById`。

3. **`t_credit_application`**（`schema.sql:76-102`）：授信申请表，主键 `application_id VARCHAR(64)`，仅用于授信立项/重检/调整审批，不含 `quota_id`。
4. **`t_usage_application`**（`schema.sql:135-164`）：用信申请表，主键 `usage_id VARCHAR(64)`，含 `quota_id`、`product_type`、`usage_amount`、`contract_no`、`loan_note_no`、`disbursement_date`、`maturity_date`、`status ENUM('DRAFT','SUBMITTED','IN_REVIEW','APPROVED','REJECTED','CANCELLED','EXECUTED')`，结构上**可承载逐笔用信记录**，但当前与 `occupyQuota` 尚未强绑定。
5. **`t_risk_warning`**（`schema.sql:216-239`）：`warning_id BIGINT AUTO_INCREMENT`，状态 `ENUM('UNHANDLED','HANDLING','HANDLED','IGNORED')`（注意与 `migration_to_optimized_schema.sql` 的 `RESOLVED` 枚举差异）。
6. **`t_sys_param_config`**（`schema.sql:287-305`）：`param_id VARCHAR(64)`，唯一键 `uk_param_code (param_code)`，`data_type ENUM('STRING','NUMBER','DATE','JSON')`。

---

## 5. `CustomerQuota` 全仓引用点与物理表

- **对应物理表**：`customer_quotas`（**不在 `schema.sql` 中！属于历史遗留表**）。
- **引用点**：
  - 实体：`entity/CustomerQuota.java`
  - Mapper/Repo：`mapper/CustomerQuotaMapper.java` + `CustomerQuotaMapper.xml`；`repository/CustomerQuotaRepository.java` + `CustomerQuotaRepository.xml`（两套均读写 `customer_quotas`）
  - 关联引用：`QuotaTransactionMapper.xml:97`、`QuotaTransactionRepository.xml:97`（`customer_quota_id`）
  - Service/Controller：`QuotaService.java`、`impl/QuotaServiceImpl.java`、`controller/QuotaController.java`（挂载在 `/api/quota/**`）
  - 注：`UnifiedCreditController.java:626`、`UnifiedCreditServiceImpl.java:2138`、`frontend/src/api/quota.js:141` 及 `QuotaQueryView.vue:329,382` 中的 `getCustomerQuotaHierarchy` **仅方法名相似，实际查询 `t_credit_quota`，与 `customer_quotas` 无关**。
- **测试引用**：**0 个**单测引用 `CustomerQuota`。

---

## 6. `UnifiedCreditServiceImpl` 分布式锁与事务细节

- **类级事务注解**：`UnifiedCreditServiceImpl.java:30` 在类上标注了 `@Transactional`。
- **实际嵌套顺序**：**先事务，后加锁；先解锁，后提交事务（存在并发竞态窗口）**。
  - 进入 `occupyQuota`（第 365 行）时 Spring 已开启 DB 事务；
  - 方法内第 371–372 行获取主锁 `lock = redissonClient.getLock(lockKey); lock.lock(30, TimeUnit.SECONDS);`；
  - 方法内第 434–438 行获取 `ancestorLocks`：通过 `sortByQuotaId(sharedAncestors)` **已按 `quotaId` 升序加锁防死锁**，锁键为 `quota_lock_id_{quotaId}`（第 2207 行）；
  - 第 501–509 行 `finally` 中按**逆序先释放 `ancestorLocks` 再释放主锁 `lock`**，随后方法返回时 Spring 才提交/回滚 DB 事务。
- **锁参数细节**：
  - 使用 `lock.lock(30, TimeUnit.SECONDS)`（**固定 `leaseTime = 30s`，会禁用 Redisson watchdog 自动续期**）；
  - **未使用 `tryLock` / `waitTime`**（争抢时无限等待，易堆积线程）。
- **其他方法**：`releaseQuota` 等（lines 516–1367）均仅获取单把 `lock`（`quota_lock_{customerId}_{quotaType}`），无 `ancestorLocks`。
- **对后续 PR 的建议**：涉及资金/额度扣减的写接口必须重构为 **「锁包事务」**（在非 `@Transactional` 外层方法加锁，内部通过代理或 `TransactionTemplate` 开启事务，确保事务提交后再解锁），并评估改用 `tryLock(waitTime, -1, TimeUnit.SECONDS)` 以启用 watchdog 或合理超时失败。

---

## 7. `app.preoccupy.*` 与 `app.patrol.*` 调度逻辑

- **配置来源**：`application.properties:49-53`
  - `app.scheduling.enabled=${APP_SCHEDULING_ENABLED:true}`
  - `app.preoccupy.ttl-hours=${APP_PREOCCUPY_TTL_HOURS:24}`
  - `app.preoccupy.check-interval-ms=${APP_PREOCCUPY_CHECK_INTERVAL_MS:3600000}`
  - `app.patrol.cron=${APP_PATROL_CRON:0 30 1 * * ?}`
  - `app.usage-rate.threshold=${APP_USAGE_RATE_THRESHOLD:0.8}`
- **承载类**：`config/ScheduledTasks.java`（`@ConditionalOnProperty("app.scheduling.enabled")`，第 20 行）调用 `service/MaintenanceService.java`：
  1. `releaseExpiredPreOccupies`（`fixedDelay` 默认 1 小时，`initialDelay = 60s`）：扫描 `t_quota_usage_detail` 中 `transaction_type='PRE_OCCUPY'` 且早于 `now - ttlHours` 的记录，检查同 `business_ref_no` 是否已有 `CANCEL_PRE_OCCUPY` / `OCCUPY` / `PRE_OCCUPY_EXPIRE`；未结算则扣减 `frozen_quota` 并补写一条 `PRE_OCCUPY_EXPIRE` 流水（`MaintenanceService.java:63-113`）。**注意**：该方法未加 Redisson 分布式锁，多实例部署存在重复释放风险；且 `available_quota` 为生成列时第 90 行 Java 赋值不生效。
  2. `dailyPatrol`（cron 默认每日 `01:30`）：依次执行 `expireOverdueQuotas()`（`ACTIVE` -> `EXPIRED`）、`patrolRiskIndexes()`（委托 `unifiedCreditService.checkAllRiskIndexes()`）、`patrolUsageRate(threshold)`（超阈值写入 `t_risk_warning`，`warning_code = "AUTO_USAGE_" + quotaId`，防同额度重复未处理预警）。

---

## 8. 鉴权拦截配置与 `/api/v1/inbound/**` 放行建议

- **`AuthFilter.java`**（`OncePerRequestFilter`，第 26–84 行）：
  - 放行白名单（第 46–53 行）：`!enabled`、`OPTIONS`、非 `/api/` 路径、`/api/v1/auth/login`、`/actuator*`。
  - 其余 `/api/**` 强制校验 `Authorization: Bearer <JWT>`，解析失败返回 `401` 并补 CORS 头。
  - 权限控制：`/api/v1/system*` 仅 `ADMIN`；写请求（`POST/PUT/DELETE`）除 `/api/v1/auth*` 与 `/api/v1/ai/` 外拦截纯 `VIEWER`（返回 `403`）。
- **`WebConfig.java`**：注册 CORS 白名单（`/api/**`）与 `OperationLogInterceptor`（`/api/**`）。
- **接入 `/api/v1/inbound/**` HMAC 验签建议**：
  1. 在 `AuthFilter` 白名单新增 `|| path.startsWith("/api/v1/inbound/")`；
  2. 新增独立 `HmacInboundAuthFilter`（仅匹配 `/api/v1/inbound/**`，`@Order` 置于 `AuthFilter` 同级或之前），强制校验 `X-App-Key`、`X-Timestamp`（防重放时间窗如 ±5 分钟）、`X-Nonce`（Redis SETNX 去重）、`X-Signature`（`HMAC-SHA256(secret, method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + sha256(body))`）；
  3. 仅允许环境变量/密钥表注入密钥，严禁硬编码；失败统一返回 `401/403` 并记录审计日志。

---

## 9. 后端核心路由与前端模块职责摘要

### 后端核心路由
- **`PreflightCheckController`**（`/api/v1/quotas`）：
  - `POST /api/v1/quotas/preflight-check`（入参 `PreflightCheckRequestDTO`，出参 `ApiResponse<PreflightCheckResponseDTO>`）
- **`QuotaController`**（遗留 `/api/quota`，走 `customer_quotas` 表）：
  - `POST /check|consume|release|adjust|freeze|unfreeze|allocate|recover|enable|disable|distribute-group`
  - `GET /customer/{customerId}/quota/{quotaTypeId}`、`/customer/{customerId}/total`、`/group/{groupId}`、`/group/{groupId}/members`
- **`UnifiedCreditController`**（主线 `/api/v1`，共 50+ 路由）：
  - 客户/集团/关联方：`/customers/**`、`/group-relationships/{id}`、`/customer-affiliates/{id}`
  - 授信与用信申请：`/customers/{id}/applications`、`/credit-applications/{id}`、`/usage-applications/**`
  - 额度 CRUD 与操作：`/quotas`、`/{quotaId}`、`/quotas/{quotaId}/{occupy|release|pre-occupy|cancel-pre-occupy|freeze|unfreeze|enable|disable|adjust|distribute|usage-details|hierarchy}`、`/quotas/check`、`/customers/{id}/quota-summary|quota-hierarchy`、`/groups/{id}/quota-summary|member-quotas`
  - 风控与审批：`/risk-indexes/**`、`/risk-warnings/**`、`/risk-check/batch`、`/approval-processes/**`、`/approval-nodes/{id}/complete`

### 前端关键模块职责
- `views/preflight/PreflightCheck.vue`：只读额度预检试算入口（挂载 P2-1 `ScenarioSimulator.vue`）。
- `views/quota/{QuotaList,ProductQuotaConfig}.vue`：额度台账 CRUD 与产品额度配置规则管理。
- `views/demo/DemoCenter.vue`：演示造数与重置入口（调用 `api/demo.js`）。
- `views/postloan/{CollateralList,LoanClassification,OverdueCollection,PostLoanInspection,QuotaAnnualReview}.vue`：贷后五大台账管理。
- `components/ai/ScenarioSimulator.vue`：纯确定性情景滑杆 + 临界反推组件（依赖 `utils/quotaCalc.js`）。
- `api/*.js`（11 个文件）：`ai.js`、`approval.js`、`customer.js`、`dashboard.js`、`demo.js`、`postloan.js`、`productQuota.js`、`quota.js`、`risk.js`、`system.js`、`view.js`，统一走 `utils/request.js`。

---

## 10. `.github/workflows/docker-publish.yml` 路径过滤与 `spring.sql.init.mode`

- **`docker-publish.yml:6-10` 路径过滤**：
  - 已包含 `'src/**'`、`pom.xml`、`Dockerfile`、`.github/workflows/docker-publish.yml`。
  - 因此 `src/main/resources/db/**` 与 `src/main/resources/mapper/*.xml` **均已覆盖**，推送 `main` 会触发镜像构建与 Railway 重部署。
- **`application.properties:11` 默认值**：
  - `spring.sql.init.mode=${SPRING_SQL_INIT_MODE:never}`（默认 `never`，不自动执行 `schema.sql`；线上实际取值**需线上控制台确认**）。

---

## 11. 现有测试清单与覆盖范围

### 后端测试（`src/test/java/com/bank/creditquota/`，共 **16 个文件**）
1. `common/JwtUtilTest.java` — JWT 签发/解析/过期
2. `common/PasswordUtilTest.java` — PBKDF2 密码哈希校验
3. `service/AiChatStreamServiceTest.java` — SSE 流式对话与断流契约
4. `service/AiDraftReviewServiceTest.java` — 审查意见草稿模板、截断检测与回退
5. `service/AiExplainServiceTest.java` — 非流式 AI 解读与降级
6. `service/AiInsightServiceTest.java` — 规则洞察接口
7. `service/AiNumberVerifierTest.java` — AI 数字一致性核验
8. `service/ApprovalClosedLoopTest.java` — 审批闭环联动
9. `service/DeleteIntegrityTest.java` — 删除完整性保护
10. `service/MaintenanceServiceTest.java` — 过期失效与超时预占释放
11. `service/MultiLayerQuotaControlTest.java` — 三层额度管控与级联
12. `service/PostLoanServiceTest.java` — 贷后模块服务
13. `service/PreflightCheckServiceTest.java` — 预检规则校验
14. `service/ProductQuotaConfigTest.java` — 产品额度配置规则
15. `service/QuotaOperationsTest.java` — 占用/释放/幂等核心操作
16. `service/RiskAutoWarningTest.java` — 自动风险预警

### 前端测试（`frontend/tests/quotaCalc.test.mjs`，5 组断言）
1. 水位配置常量与阈值（60% / 80% / >100%）
2. 正向测算与差值箭头
3. 超额占用（>100%）保护
4. 30% / 60% / 80% 临界反推（误差 ≤ 0.01 亿）
5. 非法 / 0 总额与负已用边界钳制

---

## 对 PR-1 ~ PR-8 的直接影响建议与待拍板项

| 拍板项 | 现状与风险 | 建议方案 |
| --- | --- | --- |
| **1. `t_quota_usage_detail` 是否只追加** | `DemoDataService` 调用了 `deleteByCreatedBy` 和 `updateTransactionTime`，且表缺少 `(business_ref_no, transaction_type)` 唯一约束。 | **建议新建只追加流水表 `t_credit_ledger_txn`**（含幂等唯一键与来源系统字段），保留 `t_quota_usage_detail` 兼容现有报表与 Demo 重置；或明确下线 Demo 的 `UPDATE/DELETE` 能力。 |
| **2. 金额单位转换口径** | 后端全仓 DDL 与 `quotaCalc.test.mjs` 统一为**元（`DECIMAL(18,2)`）**，前端部分展示文案用亿元/万元。 | **后端入账、API、DB 严格统一为「元」**，仅在前端展示层按 `1e4`/`1e8` 格式化，禁止混存万元/元。 |
| **3. HMAC 验签规范** | `AuthFilter` 当前拦截所有 `/api/**`（除登录/健康检查），尚无入站验签过滤器。 | 放行 `/api/v1/inbound/**` 并挂独立 `HmacInboundAuthFilter`：`HMAC-SHA256` + `X-App-Key`/`X-Timestamp`（±5 分钟）/`X-Nonce`（Redis SETNX 去重）/`X-Signature`。 |
| **4. 先库后码执行方式** | 线上 `spring.sql.init.mode` 默认 `never`；`migration_to_optimized_schema.sql` 与主线 `schema.sql` 存在 `ENUM` 与生成列冲突。 | **严禁执行 `migration_to_optimized_schema.sql`**。新增表/索引统一通过独立幂等迁移 SQL（或 `SchemaMigration` `CREATE TABLE IF NOT EXISTS`）先库后码上线，上线前需在 Railway 确认 MySQL 小版本与当前 `t_credit_quota.available_quota` 列定义。 |
| **5. 锁与事务顺序修复** | `UnifiedCreditServiceImpl` 类级 `@Transactional` 导致**先事务后锁**，且固定 `leaseTime=30s` 禁用 watchdog；`MaintenanceService` 无分布式锁。 | 在改造扣减路径时改为**锁包事务** + `tryLock` + watchdog 续期，并为定时释放预占增加分布式锁防多实例并发重入。 |
| **6. 遗留 `CustomerQuota` / `/api/quota`** | 依赖 `schema.sql` 中不存在的 `customer_quotas` 表，且无单测覆盖。 | 后续 PR 均基于主线 `t_credit_quota` + `/api/v1/**`，勿往遗留 `/api/quota` 叠加新逻辑。 |

---

## 已确认口径与 PR-2 约束

- **非循环额度（`NON_REVOLVING`）释放与还款语义分离**（负责人已拍板）：
  - 实占后的正常还款（`REPAY`）**不恢复可用额度**，保留 `cumulative_drawn_nominal` / `cumulative_drawn_exposure` 累计已用；
  - 放款前的预占撤单/取消释放（`RELEASE` / `EXPIRE_RELEASE`）**必须恢复可用额度**，且不得计入或扣死 `cumulative_drawn`。
  - 后续 **PR-2 账本引擎**与 **TC-09 单测**须严格按此口径实现与断言。
