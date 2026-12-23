<div align="center">

# 银行信贷额度管控平台

**Credit Quota Management Platform (UQMS)**

授信批复要素的权威承接方与额度占用的实时管控中枢 —— 单源账本口径 · 业务前预检 · 集团额度闭环 · AI 事实硬闸门

[![CI](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.4-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Java](https://img.shields.io/badge/JDK-17-orange.svg)](https://openjdk.org/projects/jdk/17/)
[![Vue](https://img.shields.io/badge/Vue-3.2-42b883.svg)](https://vuejs.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-blue.svg)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7.0-red.svg)](https://redis.io/)

[在线演示](https://uqms.jenkov.dpdns.org/) · [快速开始](#本地启动与测试) · [系统架构](#架构与部署拓扑) · [环境变量](#环境变量速查) · [API 概览](#api-模块概览) · [核心文档](#核心文档索引)

</div>

## 核心定位与特性

平台围绕银行授信额度的**分、用、控、查、核**构建统一账本与风控闭环，并明确区分核心能力与可选演练模块：

### 核心账本与风控能力

- **单源口径引擎**：额度总额与余额统一由 `CanonicalTotalService` 与 `QuotaBalanceCalculator` 计算（`占用 = 名义金额 − 低风险缓释`，`可用 = max(0, 限额 − 占用 − 冻结占用)`）；仅统计 `ACTIVE` 且未过期的顶层额度，禁止前端二次加总，缺失或未验证数据诚实展示 `—` 或「数据缺失」。
- **业务前预检四层试算（Dry-run）**：只读无副作用预检（`/api/v1/quotas/preflight-check`），覆盖要素校验、层级追踪、规则判定（`PASS / WARN / BLOCK`）与处置建议，不加锁、不写库；前端已拆分为 `PreflightCheck.vue` 与独立输入/结果/AI 面板组件。
- **集团额度与审批闭环**：支持集团关系管理、多级审批动作（`ApprovalActionController`）、额度生命周期控制（启用/停用/冻结/解冻/回收等）以及外币重估（`FxRevalController`）。
- **融合信贷中心与对账运维**：提供融合中心视图（`/api/v1/fusion`）、对账差异处置（`/api/v1/recon`）、核心系统与入站 HMAC 验签集成（`/api/v1/core`、`/api/v1/inbound`）及运维健康指标（`/api/v1/ops`）。
- **AI 只读协驾与事实硬闸门**：协驾严格保持 `sideEffect=false` 与 `15s` 超时，所有输出必须经过 `AiFactVerifier` 与 `AiNumberVerifier` 硬闸门校验，拦截 `UNKNOWN_ENTITY` / `ALERT_TYPE_MISMATCH` / `NUMBER_MISMATCH` 并降级为确定性规则模板。
- **双主题设计系统**：基于 `design-tokens.css` / `theme.css` 支持默认浅色主题与深色「AI 指挥舱」主题。

### 演练与可选模块

- **演练台与演示造数**：所有演示写入口统一使用 `DemoOnlyBadge` 标注；后端 `app.demo-write.enabled` 与 `app.simulator.enabled` 默认均为 `false`（Fail-Closed）。
- **贷后历史模块**：`uqms.legacy-modules.enabled` 默认 `false`（关闭时 `/api/v1/postloan/**` 等旧模块入口统一返回 HTTP 404）；前端导航默认为收敛账本模式（`ledger`）。

## 界面预览

| 工作台总览 | AI 协驾解读 |
| :---: | :---: |
| ![工作台总览](docs/screenshots/dashboard.jpg) | ![AI 协驾解读](docs/screenshots/ai-copilot.jpg) |

| ⌘K 指令栏 | 业务前预检试算 |
| :---: | :---: |
| ![指令栏](docs/screenshots/command-palette.jpg) | ![业务前预检试算](docs/screenshots/preflight.jpg) |

> 在线演示环境仅使用脱敏演示数据，不承载真实银行业务数据。

## 架构与部署拓扑

```mermaid
flowchart LR
    FE["Frontend<br/>Cloudflare Pages<br/>Vue 3.2 + Element Plus 2.3"] -->|/api/v1| BE["Backend<br/>Railway<br/>Spring Boot 4.1.4 / JDK 17"]
    BE --> MYSQL[("MySQL 8.0<br/>账本 / 迁移 V001–V011")]
    BE --> REDIS[("Redis 7.0<br/>缓存 / Redisson 4.8.0 锁")]
    BE --> LLM["OpenAI-compatible LLM<br/>只读协驾 + 事实硬闸门"]
```

| 层 | 技术与版本 |
| --- | --- |
| 后端 | JDK 17 · Spring Boot `4.1.4` · MyBatis `4.1.0` · Redisson `4.8.0` · Flyway（默认关闭） |
| 前端 | Vue `3.2` · Element Plus `2.3` · Vue CLI `5` · Vue Router `4` · Vuex `4` · ECharts `5.4` · Axios `1.3` |
| 数据 | MySQL `8.0` · Redis `7.0` |
| 质量与 CI | Maven · Node.js（`quotaCalc.test.mjs`）· GitHub Actions |

## 项目结构

```text
credit-quota-management-platform/
├── src/main/java/com/bank/creditquota/
│   ├── controller/            # REST 控制器（/api/v1，含 19 个 v1 + 1 个历史 /api/quota）
│   ├── service/               # 账本单源口径、预检、AI 硬闸门、生命周期、对账等服务
│   ├── mapper/                # MyBatis 数据访问层
│   ├── entity/ · dto/         # 领域实体与传输对象
│   └── common/                # 统一响应与异常处理
├── src/main/resources/
│   ├── application.properties # 开关默认值与环境变量绑定
│   ├── mapper/                # MyBatis XML
│   └── db/
│       ├── schema.sql         # 基线建表脚本
│       ├── migrations/        # 增量迁移 V001–V011
│       └── rollbacks/         # 对应回滚脚本（V001、V003–V011）
├── src/test/                  # JUnit 5 + Mockito 单元测试
├── frontend/
│   ├── vue.config.js          # Vue CLI 5 构建与 /api 开发代理
│   ├── package.json           # 前端依赖与脚本
│   ├── tests/
│   │   └── quotaCalc.test.mjs # 额度口径纯函数单测
│   └── src/
│       ├── api/               # 接口封装
│       ├── components/        # 含 DemoOnlyBadge、AiCopilotDrawer 等组件
│       ├── styles/            # design-tokens.css、theme.css、variables.scss
│       ├── utils/             # navScope.js、request.js、quotaCalc.js 等
│       └── views/             # 业务页面（含拆分后的 preflight/）
├── docs/                      # 一致性规范、迁移基线、验收矩阵与运维文档
├── docker-compose.yml         # 本地 MySQL + Redis + 后端编排
└── AGENTS.md                  # 贡献者与 AI 编程助手工程规范
```

## 本地启动与测试

### 前置条件

JDK 17、Maven 3.9+、Node.js（建议 20 LTS）、MySQL 8.0、Redis 7.0。

### 1. 后端

```bash
# 运行单元测试
mvn -B test

# 启动后端（默认端口 8080，可通过环境变量覆盖数据库/Redis/开关）
mvn spring-boot:run
```

数据库默认遵循「先库后码」：`spring.sql.init.mode=never`、`spring.flyway.enabled=false`。新库需先执行 `src/main/resources/db/schema.sql`，再按顺序执行 `src/main/resources/db/migrations/V001`–`V011`（详见 [Flyway 迁移基线说明](docs/stage-a-flyway-baseline.md)）。**严禁直接运行已废弃的 `migration_to_optimized_schema.sql`。**

### 2. 前端

```bash
cd frontend
npm install

# 本地开发服务器（默认代理 /api -> http://localhost:8080）
npm run serve

# 口径单测与双模式构建验证
node tests/quotaCalc.test.mjs
npm run build
VUE_APP_NAV_SCOPE=ledger npm run build
```

> **导航范围默认值提示**：当前 `frontend/src/utils/navScope.js` 中，未设置 `VUE_APP_NAV_SCOPE` 时**默认即为 `'ledger'`**（收敛账本导航，隐藏 `/postloan` 与 `/risk`）；如需展示全量菜单，请显式设置 `VUE_APP_NAV_SCOPE=all`。更多说明见 [frontend/README.md](frontend/README.md)。

### 3. Docker Compose（本地快速体验）

```bash
docker compose up -d
```

> **注意**：当前 `docker-compose.yml` 仅挂载了 `src/main/resources/db/schema.sql` 作为 MySQL 初始化脚本，**不包含 `V001`–`V011` 增量迁移**。如需完整表结构与种子数据，请在容器启动后按需补跑 `src/main/resources/db/migrations/` 下的对应 SQL。

## 环境变量速查

| 环境变量 | 适用端 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `APP_AUTH_SECRET` | 后端 | 开发占位值 | JWT 签名密钥，**生产环境必须覆盖** |
| `APP_DEMO_WRITE_ENABLED` | 后端 | `false` | 是否允许 `/api/v1/demo` 一键造数写操作（Fail-Closed） |
| `APP_SIMULATOR_ENABLED` | 后端 | `false` | 演练台受控代签代理开关（Fail-Closed） |
| `UQMS_LEGACY_MODULES_ENABLED` | 后端 | `false` | 旧模块开关；`false` 时 `/api/v1/postloan/**` 返回 404 |
| `INBOUND_HMAC_ENABLED` | 后端 | `true` | 入站接口 HMAC 验签开关（未配置客户端密钥时拒绝请求） |
| `LLM_BASE_URL` | 后端 | `https://integrate.api.nvidia.com/v1` | OpenAI 兼容 LLM 服务地址 |
| `LLM_MODEL` | 后端 | `qwen/qwen4-35b-a3b` | AI 协驾模型名称 |
| `LLM_API_KEY` | 后端 | 空 | 模型 API Key（仅经环境变量注入，严禁写入仓库） |
| `VUE_APP_API_URL` | 前端 | `/api/v1` | Axios `baseURL`（编译期变量，生产指向后端域名 `/api/v1`） |
| `VUE_APP_NAV_SCOPE` | 前端 | `ledger` | 导航作用域：`ledger` 收敛账本视图，`all` 展示全量菜单 |

其他常用数据库与 Redis 变量（`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT`、`LLM_TIMEOUT_SECONDS` 等）详见 `src/main/resources/application.properties`。

## API 模块概览

统一前缀为 `/api/v1`，统一响应格式为 `ApiResponse<T>`（历史路径 `/api/quota` 仅作兼容保留）：

| 前缀 | 控制器 | 说明 |
| --- | --- | --- |
| `/api/v1` | `UnifiedCreditController`、`PreflightCheckController` | 客户与集团关系、业务前预检、出站预检、快照导出 |
| `/api/v1/auth` | `AuthController` | 登录认证 |
| `/api/v1/dashboard` | `DashboardController` | 工作台指标 |
| `/api/v1/quotas` | `QuotaLifecycleController`、`FxRevalController` | 额度生命周期管理与外币重估 |
| `/api/v1/groups` | `GroupManagementController` | 集团额度管理 |
| `/api/v1/product-quotas` | `ProductQuotaConfigController` | 产品额度配置 |
| `/api/v1/views` | `DataViewController` | 多维只读查询视图 |
| `/api/v1/approval-actions` | `ApprovalActionController` | 审批动作与版本切换 |
| `/api/v1/fusion` | `FusionCreditCenterController` | 融合信贷中心 |
| `/api/v1/recon` | `ReconBreakController` | 对账差异处理 |
| `/api/v1/ai` | `AiExplainController` | AI 只读解读与规则草稿 |
| `/api/v1/core` | `CoreIntegrationController` | 核心系统集成 |
| `/api/v1/inbound` | `InboundIntegrationController` | 入站集成（HMAC 验签） |
| `/api/v1/ops` | `OpsHealthController` | 备份健康检查、指标与数据版本 |
| `/api/v1/system` | `SystemController` | 用户、角色与系统配置 |
| `/api/v1/demo` | `DemoController` | 演示接口（写操作默认关闭） |
| `/api/v1/postloan` | `PostLoanController` | 贷后旧模块（默认关闭返回 404） |

## 核心文档索引

- [AGENTS.md](AGENTS.md) — 贡献者与 AI 编程助手工程规范
- [frontend/README.md](frontend/README.md) — 前端开发、测试与双模式构建指南
- [docs/uqms-data-consistency-spec.md](docs/uqms-data-consistency-spec.md) — 数据一致性与单源口径规范
- [docs/stage-a-flyway-baseline.md](docs/stage-a-flyway-baseline.md) — Flyway 迁移基线与「先库后码」说明
- [docs/batch1-acceptance-matrix.md](docs/batch1-acceptance-matrix.md) — Batch 1 验收矩阵
- [docs/stage-b1-approval-action.md](docs/stage-b1-approval-action.md) — 审批动作说明
- [docs/stage-b2-migrations.md](docs/stage-b2-migrations.md) — Stage B2 迁移说明
- [docs/stage-c-rollout.md](docs/stage-c-rollout.md) — 灰度与上线方案
- [docs/部署运维方案.md](docs/部署运维方案.md) — 部署与运维方案
- [docs/数据模型与迁移设计.md](docs/数据模型与迁移设计.md) — 数据模型与迁移设计
- [docs/测试策略与验收方案.md](docs/测试策略与验收方案.md) — 测试策略与验收方案
- [docs/额度管控与报表视图系统方案.md](docs/额度管控与报表视图系统方案.md) — 额度管控与报表视图系统方案

## 安全与许可证

- **安全声明**：JWT、HMAC 与 LLM 凭证严禁提交至仓库，均通过环境变量注入；安全与运维开关默认遵循 Fail-Closed 原则。
- **许可证**：本仓库暂未声明开源许可证，默认保留全部权利；如需使用请先与作者联系。
