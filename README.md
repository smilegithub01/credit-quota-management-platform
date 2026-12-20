<div align="center">

# 银行信贷额度管控平台

**Credit Quota Management Platform**

授信批复要素的权威承接方与额度占用的实时管控中枢 —— 额度层级管控 · 实时占用与释放 · 业务前预检试算

[![CI](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml/badge.svg)](https://github.com/smilegithub01/credit-quota-management-platform/actions/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-17-orange.svg)](https://openjdk.org/projects/jdk/17/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Vue](https://img.shields.io/badge/Vue-3.2-42b883.svg)](https://vuejs.org/)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-blue.svg)](https://www.mysql.com/)
[![Redis](https://img.shields.io/badge/Redis-7-red.svg)](https://redis.io/)

[在线演示](https://uqms.jenkov.dpdns.org/) · [快速开始](#快速开始) · [核心能力](#核心能力) · [系统架构](#系统架构) · [API 概览](#api-概览)

</div>

---

## 项目简介

本平台围绕银行授信业务的核心问题 —— **额度如何分、如何用、如何控、如何查** —— 构建了一套完整的额度管控闭环：

- **分得清**：集团 → 客户 → 产品多层额度体系，共享额度与预分配额度两种模式并存，占用自下而上穿透扣减；
- **用得准**：占用、释放、预占、冻结、解冻全生命周期管理，分布式锁统一键设计保障并发下不超额；
- **控得住**：业务发生前先做无副作用预检试算（Dry-run），规则逐条判定 PASS / WARN / BLOCK，再决定是否放行；
- **查得明**：多维查询视图、工作台指标与风险预警，把额度状态、占用明细和风险信号放在一处。

> 说明：在线演示环境使用演示数据，仅供功能体验与学习交流，不承载真实银行业务数据。

## 界面展示

### 工作台总览
授信总额、已用额度、可用额度与风险分布一屏掌握，待审批与未处理预警实时提醒。

![工作台总览](docs/screenshots/dashboard.jpg)

### AI 协驾解读
只读协驾基于真实接口数据生成态势解读（`sideEffect=false`，不锁库、不改额度），回答标注「AI 解读 / 规则模板」来源，数字与工作台一致。

![AI 协驾解读](docs/screenshots/ai-copilot.jpg)

### ⌘K 指令栏
键盘唤起指令栏，AI 提问与业务页面跳转一处完成，只读指令不修改真实额度。

![指令栏](docs/screenshots/command-palette.jpg)

### 业务前预检试算
无副作用 Dry-run：配置试算要素后逐条规则判定，卡点定位与可行解法同屏呈现。

![业务前预检试算](docs/screenshots/preflight.jpg)

## 核心能力

### 额度管控引擎

- 多层额度层级：集团额度、客户额度、产品额度、临时额度，支持父子层级与共享天花板级联扣减
- 完整生命周期：创建、分配、占用、释放、预占（预约锁定）、取消预占、冻结、解冻、启用 / 停用、回收
- 并发安全：基于 Redisson 的分布式锁，统一额度维度锁键（`quota_lock_id_{quotaId}`），多祖先加锁按 `quotaId` 升序，避免死锁
- 事务一致性：异常路径统一 `markRollbackOnly`，杜绝部分写入

### 业务前预检试算（Pre-flight Check）

- 无副作用 Dry-run：只读试算，不加锁、不写库、不改变任何真实额度
- 规则逐条判定：额度存在性、可用额度、产品规则、层级穿透、状态与期限等逐项给出 PASS / WARN / BLOCK
- 三栏工作台：试算输入、规则判定链、层级追踪与处置建议同屏呈现

### 产品额度配置化

- 产品规则动态读取：产品限额、状态与参数由配置服务统一供给，不在代码中硬编码
- 产品额度配置管理界面，规则变更即时生效于预检与占用链路

### 贷后管理

- 押品台账：抵质押物登记、评估与重估提醒，自动计算可担保额度与担保覆盖率
- 贷后检查：首次 / 常规 / 专项检查，关注与风险结论自动生成预警
- 五级分类：正常 / 关注 / 次级 / 可疑 / 损失，按监管口径计提拨备
- 逾期催收：逾期台账与催收记录，逾期超 90 天自动预警
- 额度年审：年度重检草稿 / 提交 / 审批流转，审批通过后联动调整授信总量

### 风险与审批

- 风险监控指标、风险预警（分级、处置跟踪）、风险总览
- 审批流程：多级审批节点、进度跟踪与结果统计
- 客户管理：客户信息、关联方与客户等级

### 现代化前端

- 浅色金融科技设计系统：设计令牌（Design Tokens）统一色彩、间距与圆角
- Vue 3 + Element Plus 企业级界面，ECharts 数据可视化
- 工作台、额度管理、多维查询、预检试算等完整业务页面

## 系统架构

```mermaid
flowchart LR
    subgraph Client["前端"]
        FE["Vue 3 + Element Plus<br/>工作台 / 额度 / 预检 / 贷后 / 风险"]
    end
    subgraph Server["后端 Spring Boot 3.2"]
        API["REST API /api/v1"]
        SVC["额度引擎 · 预检引擎<br/>产品配置 · 贷后 · 风险"]
        LOCK["Redisson 分布式锁"]
    end
    subgraph Data["数据层"]
        MYSQL[("MySQL 8<br/>额度台账 / 占用明细")]
        REDIS[("Redis 7<br/>缓存 / 分布式锁")]
    end
    FE -->|Axios / JSON| API
    API --> SVC
    SVC --> LOCK
    SVC --> MYSQL
    LOCK --> REDIS
```

| 层 | 技术 |
| --- | --- |
| 后端 | Java 17 · Spring Boot 3.2 · MyBatis 3.0.3 · Spring Validation / Cache / Actuator |
| 前端 | Vue 3.2 · Vue Router 4 · Vuex 4 · Element Plus 2.3 · ECharts 5 · Axios |
| 数据 | MySQL 8 · Redis 7 · Redisson 3.24 |
| 构建与 CI | Maven · npm / Vue CLI 5 · GitHub Actions（后端测试 + 前端构建） |
| 部署 | Docker Compose 一键启动；前端可独立部署至 Cloudflare Pages / GitHub Pages |

## 快速开始

### 方式一：Docker Compose（推荐）

```bash
git clone https://github.com/smilegithub01/credit-quota-management-platform.git
cd credit-quota-management-platform
docker compose up -d
```

启动后访问后端 `http://localhost:8080`。Compose 会同时拉起 MySQL 8 与 Redis 7，并自动初始化数据库结构。

### 方式二：本地开发

前置条件：JDK 17、Maven 3.9+、Node.js 20、MySQL 8、Redis 7。

```bash
# 后端（默认连接本地 MySQL / Redis，可用环境变量覆盖）
mvn spring-boot:run

# 前端（另开终端）
cd frontend
npm ci --no-audit --no-fund
npm run serve
```

常用环境变量：`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`SPRING_DATA_REDIS_HOST`、`SPRING_DATA_REDIS_PORT`。

前端导航收敛（Vue CLI 编译期变量）：

- `VUE_APP_NAV_SCOPE=ledger`：仅聚焦授信额度账本、预检、演练台（可配合 `VUE_APP_SIM_ENABLED=false` 关闭）与系统管理核心路径，隐去押品/贷后、五级分类、逾期催收、年审、风险监控红标及 AI 协驾聊天入口；
- 未设置或设为 `all`：保留现有完整菜单兼容。

## API 概览

统一前缀 `/api/v1`，统一响应结构 `ApiResponse<T>`。主要资源：

| 前缀 | 说明 |
| --- | --- |
| `/api/v1/auth` | 登录认证 |
| `/api/v1/dashboard` | 工作台指标 |
| `/api/v1/quotas` | 额度占用 / 释放 / 预占 / 冻结及预检试算 |
| `/api/v1/quotas/preflight-check` | 业务前预检（只读 Dry-run） |
| `/api/v1/product-quotas` | 产品额度配置 |
| `/api/v1/views` | 多维查询视图（只读） |
| `/api/v1/postloan` | 贷后管理（押品 / 检查 / 分类 / 催收 / 年审） |
| `/api/v1/system` | 用户 / 角色 / 系统配置 |
| `/api/v1/demo` | 演示数据 |

预检试算示例：

```http
POST /api/v1/quotas/preflight-check
Content-Type: application/json

{
  "customerId": "C10001",
  "productType": "WORKING_CAPITAL",
  "actionType": "OCCUPY",
  "amount": 500000
}
```

响应包含总体结论（PASS / WARN / BLOCK）、逐条规则判定、额度层级追踪与处置建议，且保证无任何副作用。

> 历史接口 `/api/quota` 为兼容保留的旧路径，新功能统一在 `/api/v1` 下开发。

## 项目结构

```text
credit-quota-management-platform/
├── src/main/java/com/bank/creditquota/
│   ├── controller/     # REST 接口（/api/v1）
│   ├── service/        # 额度引擎、预检引擎、贷后与风险服务
│   ├── mapper/         # MyBatis 数据访问
│   ├── entity/ · dto/  # 领域实体与传输对象
│   └── common/         # 统一响应、异常与工具
├── src/main/resources/db/schema.sql   # 数据库结构
├── src/test/           # JUnit 5 + Mockito 单元测试
├── frontend/           # Vue 3 前端（Vue CLI 5）
│   └── src/
│       ├── views/      # 工作台 / 额度 / 预检 / 贷后 / 风险等页面
│       ├── api/        # 接口模块
│       └── styles/     # 设计令牌与全局样式
├── docker-compose.yml  # MySQL + Redis + 应用一键编排
├── AGENTS.md           # 贡献者与 AI 协作者工程规范
└── docs/               # 设计与实施文档
```

## 测试与质量

```bash
# 后端单元测试
mvn test

# 后端打包（CI 同步执行测试）
mvn -B clean package

# 前端构建
cd frontend && npm ci --no-audit --no-fund && npm run build
```

GitHub Actions 在每次推送与 Pull Request 时自动运行后端测试与前端构建，另有 Codacy 安全扫描。

## 工程规范

- 分布式锁必须使用统一额度维度锁键，多祖先加锁按 `quotaId` 升序；
- 事务方法内不得吞异常，失败必须回滚；
- 预检与视图接口严格只读、无副作用；
- 产品规则一律动态读取，不硬编码限额与状态。

完整规范见 [AGENTS.md](AGENTS.md)。

## 路线图

- [x] 多层额度管控与并发安全占用
- [x] 产品额度配置化
- [x] 业务前预检试算（无副作用 Dry-run）
- [x] 贷后管理闭环（押品 / 检查 / 分类 / 催收 / 年审）
- [x] 现代化浅色设计系统与预检工作台升级
- [ ] 后端接口文档（OpenAPI）自动生成
- [ ] 更完整的集成测试与压测基线

## 参与贡献

欢迎提交 Issue 与 Pull Request。提交前请确保：

1. 后端 `mvn test` 与前端 `npm run build` 均通过；
2. 遵循 [AGENTS.md](AGENTS.md) 的工程规范；
3. 提交信息清晰说明变更意图。

## 许可证

本仓库暂未声明开源许可证，默认保留全部权利；如需使用请先与作者联系。

---

<div align="center">

**把控每一寸授信风险** —— 全行授信额度统一管控 · 实时占用监控 · 智能风险预警

</div>
