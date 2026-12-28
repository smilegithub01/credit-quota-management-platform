<div align="center">

# 银行信贷额度管控平台 · UQMS

**Credit Quota Management Platform**

面向信贷经办、审批与运营团队，统一管理集团、客户和产品额度，在放款前核验可用敞口与限制条件。

[![CI](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml)
[![Java 17](https://img.shields.io/badge/Java-17-315679.svg)](https://openjdk.org/projects/jdk/17/)
[![Spring Boot 4.1.4](https://img.shields.io/badge/Spring%20Boot-4.1.4-447934.svg)](pom.xml)
[![Vue 3](https://img.shields.io/badge/Vue-3-18775B.svg)](frontend/package.json)
[![MySQL 8.0](https://img.shields.io/badge/MySQL-8.0-315679.svg)](src/main/resources/db/)
[![Redis 7](https://img.shields.io/badge/Redis-7-A5342A.svg)](docker-compose.yml)

[在线演示](https://uqms.jenkov.dpdns.org/) · [本地启动](STARTUP_GUIDE.md) · [预检示例](#一笔授信的两次预检) · [系统架构](#架构与部署拓扑) · [API 概览](#api-模块概览) · [文档索引](#核心文档索引)

</div>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/dashboard-dark.jpg">
  <img src="docs/screenshots/dashboard.jpg" alt="UQMS 工作台，展示全行授信总额、已用与可用额度、客户额度构成和待办复核" width="100%">
</picture>

<p align="center">
  工作台实机截图 · 本地样例数据 · <a href="docs/screenshots/dashboard.jpg">浅色账本</a> · <a href="docs/screenshots/dashboard-dark.jpg">AI 指挥舱</a>
</p>

## 一笔授信的两次预检

客户准备提款，经办人需要确认**还能用多少额度，哪一层限制了本次提款**。以样例客户恒远科技（`CUST0002`）的综合授信 `#2` 为例，限额 1.2 亿元，已占用 4,500 万元，当前可用 7,500 万元。保持客户、产品和 12 个月期限相同，只改变申请金额。

| 申请 100 万元 · `PASS` | 申请 8,000 万元 · `BLOCK` |
| :---: | :---: |
| [![通过项与拟投放后的额度构成](docs/screenshots/preflight-pass-detail.jpg)](docs/screenshots/preflight.jpg) | [![品种分项阻断及 500 万元缺口](docs/screenshots/preflight-block-detail.jpg)](docs/screenshots/preflight-block.jpg) |
| 6 项校验通过，预计剩余 7,400 万元 | 品种分项额度不足，缺口 500 万元 |

两次试算都不会预占、冻结或扣减额度。服务会尝试保存预检快照，供后续导出核对单。实际判定取决于试算时的余额、有效期和规则。[复现这组试算](STARTUP_GUIDE.md#4-验证一笔业务) · [查看预检服务](src/main/java/com/bank/creditquota/service/PreflightCheckService.java)

## 业务入口

| 工作任务 | 页面 | 核查重点 |
| --- | --- | --- |
| 核实客户可用额度 | 额度台账 `/quota`、[多维查询视图](docs/screenshots/quota-hierarchy.jpg) `/query` | 按客户查额度树，按单笔额度追溯上级管控链，核对共享上限、预分配和用信流水 |
| 放款前试算 | [业务前预检](docs/screenshots/preflight.jpg) `/preflight` | 核对产品、批复、单户和集团各层限制，查看通过、提示、附条件通过或阻断原因 |
| 管理额度变化 | 生命周期 `/lifecycle`、运维复核 `/approval` | 跟踪到期额度、临时限额和批复切换。运维操作由不同人员发起和复核 |
| 处理对账差异 | 对账差错中心 `/recon` | 按批次核对核心系统与本地账本的差异，提交处置并跟踪复核状态 |
| 解读当前数据 | [快速指令](docs/screenshots/command-palette.jpg) `Ctrl/⌘ + K`、[智能协驾](docs/screenshots/ai-copilot.jpg) | 查看工作台摘要、预检依据与审查意见草稿。协驾只读，正式操作仍需业务授权 |

### 额度口径

[CanonicalTotalService](src/main/java/com/bank/creditquota/service/CanonicalTotalService.java) 先筛选 `ACTIVE` 且未过期的额度，再按父子关系去重。父节点已在有效集合中时，子节点不重复计入汇总。冻结、停用或过期的额度对汇总贡献为零。

[QuotaBalanceCalculator](src/main/java/com/bank/creditquota/service/QuotaBalanceCalculator.java) 逐笔计算有效额度余额，再汇总结果。

```text
敞口占用 = 名义金额 − 低风险缓释
可用额度 = max(0, 限额 − 敞口占用 − 冻结占用)
```

核对工作台数字时，查看 `GET /api/v1/dashboard/summary` 返回的 `filterBasis`。其中 `includedRowCount`、`excludedRowCount` 和 `excludedByReason` 说明哪些记录参与了汇总。前端直接使用后端结果，缺失或未核验的数据应显示 `—` 或「数据缺失」。详见[数据一致性规范](docs/uqms-data-consistency-spec.md)。

## 本地启动与测试

**首次运行请从[本地启动指南](STARTUP_GUIDE.md)开始。** 准备 JDK 17、Maven、Node.js ≥ 22.11.0、MySQL 8.0 和 Redis 7。按指南初始化本地库、执行 V001–V011，并通过环境变量配置数据库凭证、JWT 密钥和首次登录密码。

> 原始 `schema.sql` 包含为旧库准备的重复加列语句，直接导入新库会报 `ERROR 1060`。仓库的 Docker Compose 也只挂载了这份基线。请使用[空库导入步骤](STARTUP_GUIDE.md#1-初始化本地数据库)，已有数据库请走[存量库升级流程](docs/stage-a-flyway-baseline.md#存量库升级)。

配置就绪后，在两个终端分别启动服务。

```bash
# 终端 A · 仓库根目录
mvn spring-boot:run
```

```bash
# 终端 B · 仓库根目录
cd frontend
npm ci --no-audit --no-fund
npm run serve -- --port 8081
```

访问 [工作台登录页](http://localhost:8081/#/login) 和 [后端健康检查](http://localhost:8080/actuator/health)。未配置 `UQMS_ADMIN_INIT_PASSWORD` 且库中没有 `admin` 时，启动程序会跳过创建管理员。

<details>
<summary>运行单元测试与前端构建</summary>

```bash
# 从仓库根目录执行，前端已安装依赖
mvn -B test
cd frontend
node tests/quotaCalc.test.mjs
npm run build
VUE_APP_NAV_SCOPE=ledger npm run build
VUE_APP_NAV_SCOPE=all npm run build
```

默认构建与显式 `ledger` 构建使用相同的导航范围。`all` 可用于核对扩展菜单。岗位视角、账号权限与后端开关仍然生效，详见[前端开发指南](frontend/README.md)。

</details>

## 架构与部署拓扑

```mermaid
flowchart LR
    UI["Vue 3 工作台"] -->|HTTPS /api/v1| API["Spring Boot 4.1.4"]
    EXT["授信及核心系统"] -->|入站 HMAC 验签| API
    API -->|MyBatis| DB[("MySQL 8.0<br/>额度、流水、快照")]
    API -->|Redisson| CACHE[("Redis 7<br/>缓存与分布式锁")]
    API --> AI["只读协驾服务"]
    AI -. 可选调用 .-> MODEL["兼容 OpenAI API 的模型"]
```

- **前端**使用 Vue CLI 5、Element Plus、Vue Router、Vuex 和 ECharts。开发代理见 [vue.config.js](frontend/vue.config.js)，静态站点发布见 [Pages 工作流](.github/workflows/deploy.yml)。
- **后端**使用 JDK 17、MyBatis 4.1.0 和 Redisson 4.8.0。镜像构建见 [Dockerfile](Dockerfile) 和 [镜像发布工作流](.github/workflows/docker-publish.yml)。
- **数据库**按[迁移说明](docs/stage-a-flyway-baseline.md)先升级再部署。保持 `spring.sql.init.mode=never`、`spring.flyway.enabled=false`。严禁运行 `migration_to_optimized_schema.sql`。
- **协驾**保持 `sideEffect=false`，模型调用超时为 15 秒。`AiFactVerifier` 和 `AiNumberVerifier` 校验实体、预警类型和数字，校验失败时回退到确定性规则模板。

## 环境变量速查

后端在启动时读取[应用配置](src/main/resources/application.properties)，前端在编译时读取 `VUE_APP_*`。前端变量会进入浏览器产物，严禁存放密钥。

| 变量 | 默认值或来源 | 用途 |
| --- | --- | --- |
| `PORT` | `8080` | 后端 HTTP 端口 |
| `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` | 本地 `credit_quota_db` | 数据库连接与应用账号 |
| `SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT` | `localhost`、`6379` | Redis 连接 |
| `APP_AUTH_SECRET` | 开发占位值 | JWT 签名密钥，部署时通过环境变量注入独立密钥 |
| `UQMS_ADMIN_INIT_PASSWORD` | 空 | 仅用于首次创建 `admin` |
| `INBOUND_HMAC_ENABLED` | `true` | 入站验签，缺少对应来源系统密钥时拒绝请求 |
| `APP_DEMO_WRITE_ENABLED`、`APP_SIMULATOR_ENABLED` | 均为 `false` | 分别控制演示造数与重置、演练台代签代理 |
| `UQMS_LEGACY_MODULES_ENABLED` | `false` | 关闭时 `/api/v1/postloan/**` 返回 HTTP 404 |
| `LLM_BASE_URL`、`LLM_MODEL`、`LLM_API_KEY` | 地址与模型见配置，密钥默认空 | 可选模型服务，凭证仅存于后端 |
| `VUE_APP_API_URL` | `/api/v1` | 前端 API 基址，跨域部署需包含后端域名和版本前缀 |
| `VUE_APP_NAV_SCOPE`、`VUE_APP_SIM_ENABLED` | `ledger`、`true` | 前端导航范围和演练台入口，独立于后端写权限 |

## API 模块概览

新接口统一使用 `/api/v1`。登录后通过 `Authorization: Bearer <token>` 访问受保护的业务接口。`/inbound/**` 由独立的 HMAC 过滤器验签。历史路径 `/api/quota` 仅保留兼容。

| 模块 | 路径（省略 `/api/v1`） | 主要用途 |
| --- | --- | --- |
| 身份与系统 | `/auth`、`/system` | 登录、当前用户、角色与系统配置 |
| 工作台与视图 | `/dashboard`、`/views` | 汇总、集团视图、客户下钻和用信流水 |
| 客户与额度 | `/customers`、`/groups`、`/quotas`、`/product-quotas` | 集团关系、额度层级、占用与释放、生命周期及外币重估 |
| 业务前预检 | `/quotas/preflight-check`、`/outbound/precheck`、`/preflight/{snapshotNo}/export` | 试算与 HTML、CSV、JSON 核对单导出 |
| 风控与复核 | `/fusion`、`/approval-actions`、`/recon` | 预警、规则、双人复核与对账处置 |
| 协驾与集成 | `/ai`、`/core`、`/inbound` | 只读解读、核心预占与确认、外部业务同步 |
| 运维与可选功能 | `/ops`、`/demo`、`/postloan` | 健康指标、数据版本、演练与历史贷后模块 |

标准响应为 `ApiResponse<T>`（`code`、`message`、`data`）。部分已有查询直接返回对象或数组，快照导出返回文件，协驾流式对话使用 SSE。接入时请核对[控制器](src/main/java/com/bank/creditquota/controller/)与[可运行的联调示例](STARTUP_GUIDE.md#可选的接口联调)。

## 核心文档索引

| 读者 | 推荐阅读 |
| --- | --- |
| 首次使用 | [启动与验证](STARTUP_GUIDE.md) · [数据一致性规范](docs/uqms-data-consistency-spec.md) |
| 开发与评审 | [工程规范](AGENTS.md) · [前端开发](frontend/README.md) · [Batch 1 验收矩阵](docs/batch1-acceptance-matrix.md) |
| 数据库与发布 | [迁移基线](docs/stage-a-flyway-baseline.md) · [审批动作](docs/stage-b1-approval-action.md) · [临时额度与批复版本](docs/stage-b2-migrations.md) · [对账上线](docs/stage-c-rollout.md) |
| 设计参考 | [NEXUS 交互原型](docs/prototype/uqms-ai-prototype.html) · [界面重构原型](docs/prototype/uqms-ui-redesign.html)（下载后在浏览器打开） |
| 历史方案 | [系统设计](docs/额度管控与报表视图系统方案.md) · [数据模型](docs/数据模型与迁移设计.md) · [测试策略](docs/测试策略与验收方案.md) · [部署运维](docs/部署运维方案.md) |

## 安全与许可证

演示环境仅使用样例数据。JWT、HMAC、数据库及模型凭证均通过环境变量注入，禁止提交至仓库。演示写入默认关闭，造数和重置还需要显式确认。

本仓库暂未声明开源许可证，默认保留全部权利。如需使用请先与作者联系。
