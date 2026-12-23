# AGENTS.md

面向人类开发者与 AI 编程助手的仓库协作与工程规范（对应 `credit-quota-management-platform`）。

## 技术栈

- **后端**：JDK 17 · Spring Boot `4.1.4`（含 `spring-boot-jackson2` 兼容模块）· MyBatis `4.1.0` · MySQL `8.0` · Redis `7.0` / Redisson `4.8.0` · Flyway（依赖已引入，默认关闭）· Lombok · JUnit 5 + Mockito
- **前端**：Vue `3.2`（`^3.2.13`）· Element Plus `2.3`（`^2.3.0`）· Vue CLI `5`（`~5.0.0`，`frontend/vue.config.js`）· Vue Router `4` · Vuex `4` · Axios `1.3` · ECharts `5.4` · vue-i18n `9` · Sass

## 核心入口与目录约定

- **规范 API 前缀**：`/api/v1`（统一响应 `ApiResponse<T>`）
  - 后端控制器（`src/main/java/com/bank/creditquota/controller/`）：
    - `UnifiedCreditController`（`/api/v1`：客户、集团关系等）
    - `PreflightCheckController`（`/api/v1`：`/quotas/preflight-check`、`/outbound/precheck`、`/preflight/{snapshotNo}/export`）
    - `AiExplainController`（`/api/v1/ai`）
    - `ApprovalActionController`（`/api/v1/approval-actions`）
    - `CoreIntegrationController`（`/api/v1/core`）
    - `FusionCreditCenterController`（`/api/v1/fusion`）
    - `FxRevalController`（`/api/v1/quotas`）
    - `GroupManagementController`（`/api/v1/groups`）
    - `InboundIntegrationController`（`/api/v1/inbound`）
    - `OpsHealthController`（`/api/v1/ops`）
    - `QuotaLifecycleController`（`/api/v1/quotas`）
    - `ReconBreakController`（`/api/v1/recon`）
    - `DashboardController`（`/api/v1/dashboard`）
    - `DataViewController`（`/api/v1/views`）
    - `ProductQuotaConfigController`（`/api/v1/product-quotas`）
    - `AuthController`（`/api/v1/auth`）
    - `SystemController`（`/api/v1/system`）
    - `DemoController`（`/api/v1/demo`）
    - `PostLoanController`（`/api/v1/postloan`，默认由 `uqms.legacy-modules.enabled=false` 关闭）
  - 历史兼容：`QuotaController`（`/api/quota`），新功能统一加在 `/api/v1`。
- **数据库脚本**：
  - `src/main/resources/db/schema.sql`：基线表结构。
  - `src/main/resources/db/migrations/`：增量迁移 `V001`–`V011`（`V001__p0_schema.sql` 至 `V011__control_rule_policy.sql`）。
  - `src/main/resources/db/rollbacks/`：对应回滚脚本（`V001`、`V003`–`V011`；`V002` 为默认值回填无独立回滚文件）。
  - `src/main/resources/db/migration_to_optimized_schema.sql`：**已废弃，严禁直接执行**。
- **前端目录**（`frontend/`）：
  - `src/api/*.js` 统一经 `src/utils/request.js`（默认 `baseURL` 为 `VUE_APP_API_URL || '/api/v1'`）。
  - `src/views/`：业务页面（含已拆分的 `preflight/`：`PreflightCheck.vue` 及 `components/` 下 `PreflightInputPanel.vue`、`PreflightResultPanel.vue`、`PreflightAiPanel.vue`、`preflight.css`、`preflightUtils.js`）。
  - `src/styles/`：`design-tokens.css`、`theme.css`、`variables.scss`、`index.scss`。
  - `src/utils/navScope.js`：`VUE_APP_NAV_SCOPE` 未设置时默认 `'ledger'`，设为 `'all'` 展示全量菜单。
  - `tests/quotaCalc.test.mjs`：前端额度口径纯函数单元测试。
  - 注意：`frontend/` 下不使用 Vite；开发代理仅以 `frontend/vue.config.js` 为准。

## 构建与验证命令

```bash
# 后端单元测试
mvn -B test

# 前端口径单测 + 默认构建 + ledger 构建
cd frontend && node tests/quotaCalc.test.mjs && npm run build && VUE_APP_NAV_SCOPE=ledger npm run build

# 前端本地开发与 Lint
cd frontend && npm run serve
cd frontend && npm run lint
```

## 不可妥协的工程红线（Non-Negotiable Guardrails）

1. **Git 流程**：严禁直推 `main`。所有改动一律走功能分支 + PR，测试通过后再合并；不要提交 `target/`、`frontend/node_modules/`、`frontend/dist/`。
2. **先库后码与迁移**：保持 `spring.flyway.enabled=false` 与 `spring.sql.init.mode=never`；增量 SQL 放 `src/main/resources/db/migrations/` 并配 `src/main/resources/db/rollbacks/` 回滚脚本；含中文种子数据的脚本开头必须写 `SET NAMES utf8mb4;`；严禁直跑废弃的 `migration_to_optimized_schema.sql`。
3. **单源口径与诚实展示**：
   - 额度总额与余额统一走 `CanonicalTotalService` + `QuotaBalanceCalculator`：
     - `占用 = 名义金额 − 低风险缓释`
     - `可用 = max(0, 限额 − 占用 − 冻结占用)`
   - 仅计 `ACTIVE` 且未过期的顶层额度（停用 / 冻结 / 过期贡献为 `0`）。
   - 禁止前端二次加总；缺失或未验证数据统一展示 `—` 或「数据缺失」，不编造假数字。
4. **并发与事务**：Redisson 分布式锁统一使用额度维度锁键（`quota_lock_id_{quotaId}` / `quota_lock_{customerId}_{quotaType}`），多祖先按 `quotaId` 升序加锁防死锁；`@Transactional` 内不得吞异常，失败必须 `markRollbackOnly()` 或抛出业务异常。
5. **AI 只读与事实硬闸门**：AI 协驾保持 `sideEffect=false`、`15s` 超时（`app.llm.timeout-seconds=15`）；所有输出必须经 `AiFactVerifier` 与 `AiNumberVerifier` 硬闸门校验（拦截 `UNKNOWN_ENTITY` / `ALERT_TYPE_MISMATCH` / `NUMBER_MISMATCH` 并降级为确定性规则模板）。
6. **安全与 Fail-Closed 开关**：
   - 默认关闭：`app.demo-write.enabled=false`、`app.simulator.enabled=false`、`uqms.legacy-modules.enabled=false`。
   - 密钥、JWT 签名串、HMAC 密钥与 LLM 凭证一律仅经环境变量注入，严禁硬编码入库。
   - 运维复核遵循 `Maker != Checker`。
   - 演示写入口与演示数据操作统一标注 `DemoOnlyBadge` 组件。
7. **双主题与 UI 令牌**：浅色默认 + 深色（`AI 指挥舱`）基于 `frontend/src/styles/design-tokens.css` 与 `theme.css`，对比度满足 WCAG AA（≥ 4.5:1），尽量不写裸硬编码色值。

## 核心参考规范

- [数据一致性规范](docs/uqms-data-consistency-spec.md)
- [Flyway 迁移基线说明](docs/stage-a-flyway-baseline.md)
- [Batch 1 验收矩阵](docs/batch1-acceptance-matrix.md)
- [部署运维方案](docs/部署运维方案.md)
- [项目总览与启动指南](README.md) · [前端指南](frontend/README.md)
