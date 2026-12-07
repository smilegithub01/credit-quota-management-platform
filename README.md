# 银行信贷额度管控平台

基于Spring Boot的银行信贷额度管控平台，实现额度管理、分配、使用、监控、风险控制等功能。

## 项目特性

- 高性能额度管控引擎
- 实时额度查询与占用
- 分布式锁保障并发安全
- 完整的额度交易记录
- 灵活的额度类型管理
- 支持集团额度与单一客户额度层级管理
- 额度启用/停用功能
- 风险监控与预警机制
- 审批流程管理
- 用信申请管理
- 客户关联方管理
- 额度预占（预留）机制

## 核心功能

### 额度管理
- **额度类型管理**（授信额度、产品额度、担保额度、临时额度）
- **额度分配与调整**
- **额度占用与释放**
- **额度冻结与解冻**
- **额度回收**
- **额度启用/停用**
- **集团额度管理**（支持集团额度与成员额度的层级关系）
- **额度预占机制**（支持业务预约和锁定）
- **额度实时监控**

### 风险管理
- **风险监控指标管理**（支持多种风险指标的实时监控）
- **风险预警管理**（自动触发预警并支持人工处理）
- **风险分级管理**（支持低、中、高、危急四级风险等级）
- **风险处置跟踪**（风险事件的全程跟踪管理）

### 审批流程
- **审批流程管理**（完整的审批流程生命周期管理）
- **审批节点管理**（支持多级审批节点）
- **审批进度跟踪**（实时审批进度跟踪）
- **审批结果管理**（审批结果记录和统计）

### 用信管理
- **用信申请管理**（完整的用信申请流程）
- **额度使用明细**（详细的额度使用记录）
- **资金用途跟踪**（资金使用情况跟踪）

### 客户管理
- **客户信息管理**（客户基本信息管理）
- **客户关联方管理**（客户关联方信息管理）
- **客户等级管理**（客户等级分类管理）

### 贷后管理
- **押品台账**（抵质押物登记、评估、重估提醒，自动计算可担保额度与担保覆盖率）
- **贷后检查**（首次/常规/专项检查计划与执行，关注/风险结论自动生成预警）
- **五级分类**（正常/关注/次级/可疑/损失，按监管标准自动计提拨备）
- **逾期催收**（逾期台账、催收记录、逾期超 90 天自动预警、全额收回自动结清）
- **额度年审**（年度重检、草稿/提交/审批流转，审批通过后联动调整授信总量）

## 数据库设计

### 表层级结构

系统采用分层架构设计：

1. **客户层级（Customer Layer）**
   - t_customer_info - 客户基础信息表
   - t_group_relationship - 集团客户关系表
   - t_customer_affiliate - 客户关联方表

2. **额度管理层（Quota Management Layer）**
   - t_credit_quota - 授信额度表
   - t_credit_application - 授信申请表
   - t_usage_application - 用信申请表
   - t_quota_usage_detail - 额度使用明细表

3. **风险监控层（Risk Monitoring Layer）**
   - t_risk_monitoring_index - 风险监控指标表
   - t_risk_warning - 风险预警表

4. **流程管理层（Process Management Layer）**
   - t_approval_process - 审批流程表
   - t_approval_node - 审批节点表

5. **系统配置层（System Configuration Layer）**
   - t_sys_param_config - 系统参数配置表

### 主要外键关系

- t_customer_info ←→ t_group_relationship (parent_customer_id/child_customer_id)
- t_customer_info ←→ t_customer_affiliate (customer_id/affiliate_id)
- t_customer_info ←→ t_credit_application (customer_id)
- t_customer_info ←→ t_credit_quota (customer_id)
- t_customer_info ←→ t_usage_application (customer_id)
- t_customer_info ←→ t_quota_usage_detail (customer_id)
- t_customer_info ←→ t_risk_monitoring_index (customer_id)
- t_customer_info ←→ t_risk_warning (customer_id)
- t_credit_quota ←→ t_quota_usage_detail (quota_id)
- t_credit_quota ←→ t_usage_application (quota_id)
- t_credit_quota ←→ t_credit_quota (parent_quota_id) - 自关联
- t_credit_application ←→ t_usage_application (application_id)
- t_approval_process ←→ t_approval_node (process_id)

### 业务流程关系

```
客户申请授信 → t_credit_application
              ↓
    审批通过 → t_credit_quota (创建额度)
              ↓
    客户用信 → t_usage_application
              ↓
    占用额度 → t_quota_usage_detail (记录占用明细)
              ↓
    风险监控 → t_risk_monitoring_index (持续监控)
              ↓
    预警触发 → t_risk_warning (生成预警)
```

### 性能优化

- 已在关键字段上建立索引
- 额度使用明细表支持按时间分区
- 采用Redis分布式锁保证并发安全

## 技术栈

- Spring Boot 3.2+
- MyBatis 3.0+
- MySQL 8.0+
- Redis (分布式缓存与锁)
- Redisson (分布式锁)
- Lombok
- Maven

## 数据库表结构

- **t_customer_info** - 客户信息表
- **t_group_relationship** - 集团客户关系表
- **t_customer_affiliate** - 客户关联方表
- **t_credit_application** - 授信申请表
- **t_credit_quota** - 授信额度表
- **t_usage_application** - 用信申请表
- **t_quota_usage_detail** - 额度使用明细表
- **t_risk_monitoring_index** - 风险监控指标表
- **t_risk_warning** - 风险预警表
- **t_approval_process** - 审批流程表
- **t_approval_node** - 审批节点表
- **t_sys_param_config** - 系统参数配置表
- **t_sys_user** - 系统用户表
- **t_sys_role** - 系统角色表
- **t_sys_user_role** - 用户角色关联表
- **t_sys_operation_log** - 操作日志表
- **t_guarantee_collateral** - 押品/担保物台账
- **t_postloan_inspection** - 贷后检查记录
- **t_loan_classification** - 贷款五级分类
- **t_overdue_record** - 逾期台账
- **t_collection_record** - 催收记录
- **t_quota_annual_review** - 额度年审

## API 接口

> **文档状态**：2026-12-07 按 `main` 分支（commit `3593999`）代码校验。
> **权威来源**：接口路径与方法以 `src/main/java/com/bank/creditquota/controller/` 为准；指标口径与报表规划见 [额度管控与报表视图系统方案](docs/额度管控与报表视图系统方案.md)。
> **维护规则**：新增或调整接口必须在同一 PR 更新本节；评审时对照 Controller 核对。代码变更后超过 30 天未同步的条目按“待校验”处理。

### 通用约定

| 项 | 说明 |
|---|---|
| Base URL | 生产 `https://backend-production-4d0c95d3.up.railway.app`，本地 `http://localhost:8080` |
| 认证 | 除 `POST /api/v1/auth/login`、`/actuator/**`、OPTIONS 预检外，`/api/**` 均需 `Authorization: Bearer <token>` |
| 响应包装 | 认证、系统管理、仪表盘接口返回 `{code,message,data}`；客户、额度、风险、审批等业务接口直接返回实体或数组（兼容既有前端） |
| 分页 | 列表接口传 `page`、`size`，返回 `{list,total,pageNum,pageSize}`；不传 `page` 返回全量数组 |
| 错误码 | 401 未登录/令牌无效；403 无权限或只读角色写操作；400 业务校验失败；404 资源不存在；500 服务器错误 |
| 权限 | `/api/v1/system/**` 仅 `ADMIN`；`VIEWER` 角色仅可读 |

登录请求与响应示例：

```http
POST /api/v1/auth/login
Content-Type: application/json

{"username": "admin", "password": "admin123"}
```

```json
{"code":200,"message":"success","data":{"token":"<JWT>","user":{"userId":1,"username":"admin","realName":"系统管理员","roles":["ADMIN"]}}}
```

### 认证接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/auth/login` | 登录，入参 `username`、`password`，返回 JWT 与用户信息 |
| POST | `/api/v1/auth/logout` | 登出（JWT 无状态，前端清除令牌） |
| GET | `/api/v1/auth/me` | 获取当前登录用户 |
| PUT | `/api/v1/auth/password` | 修改密码，入参 `oldPassword`、`newPassword`（至少 6 位） |

### 客户管理接口

| 方法 | 路径 | 说明 | 关键参数 |
|---|---|---|---|
| POST | `/api/v1/customers` | 新增客户 | 客户实体 |
| PUT | `/api/v1/customers/{customerId}` | 更新客户 | 客户实体 |
| GET | `/api/v1/customers/{customerId}` | 查询客户详情 | — |
| GET | `/api/v1/customers` | 客户列表 | `page`、`size`、`keyword`、`customerType`、`status` |
| DELETE | `/api/v1/customers/{customerId}` | 删除客户 | — |

### 集团关系与关联方接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/customers/{customerId}/groups` | 新增集团关系 |
| PUT | `/api/v1/group-relationships/{relationshipId}` | 更新集团关系 |
| GET | `/api/v1/customers/{customerId}/children` | 查询集团下级 |
| GET | `/api/v1/customers/{customerId}/parents` | 查询集团上级 |
| POST | `/api/v1/customers/{customerId}/affiliates` | 新增关联方 |
| PUT | `/api/v1/customer-affiliates/{affiliateId}` | 更新关联方 |
| GET | `/api/v1/customers/{customerId}/affiliates` | 查询关联方列表 |

### 授信申请与用信申请接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/customers/{customerId}/applications` | 提交授信申请 |
| PUT | `/api/v1/credit-applications/{applicationId}` | 更新授信申请 |
| GET | `/api/v1/credit-applications/{applicationId}` | 查询授信申请 |
| GET | `/api/v1/customers/{customerId}/applications` | 客户授信申请列表 |
| POST | `/api/v1/usage-applications` | 提交用信申请 |
| PUT | `/api/v1/usage-applications/{usageId}` | 更新用信申请 |
| GET | `/api/v1/usage-applications/{usageId}` | 查询用信申请 |
| GET | `/api/v1/customers/{customerId}/usage-applications` | 客户用信申请列表 |

### 额度管理接口

| 方法 | 路径 | 说明 | 关键参数 |
|---|---|---|---|
| POST | `/api/v1/customers/{customerId}/quotas` | 核定授信额度 | 额度实体 |
| PUT | `/api/v1/quotas/{quotaId}` | 更新额度 | 额度实体 |
| GET | `/api/v1/quotas/{quotaId}` | 查询额度详情 | — |
| GET | `/api/v1/customers/{customerId}/quotas/{quotaType}` | 按客户与额度类型查询 | — |
| GET | `/api/v1/customers/{customerId}/quotas` | 客户全部额度 | — |
| GET | `/api/v1/quotas` | 额度列表 | `page`、`size`、`customerId`、`quotaType`、`quotaStatus` |
| DELETE | `/api/v1/quotas/{quotaId}` | 删除额度 | — |
| POST | `/api/v1/quotas/check` | 额度可用性校验 | `amount` 等 |

### 额度管控接口

请求体 `QuotaRequestDTO`：`quotaId`、`customerId`、`quotaType`、`amount`、`referenceId`（业务单号，幂等键）、`businessSystem`、`businessType`、`createdBy`、`remarks`。

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/quotas/{quotaId}/occupy` | 占用额度，返回占用后余额 |
| POST | `/api/v1/quotas/{quotaId}/release` | 释放额度，不得超过已占用金额 |
| POST | `/api/v1/quotas/{quotaId}/pre-occupy` | 预占（不改 `used_quota`，单独记录） |
| POST | `/api/v1/quotas/{quotaId}/cancel-pre-occupy` | 撤销预占 |
| POST | `/api/v1/quotas/{quotaId}/freeze` | 冻结额度 |
| POST | `/api/v1/quotas/{quotaId}/unfreeze` | 解冻额度 |
| POST | `/api/v1/quotas/{quotaId}/enable` | 启用额度 |
| POST | `/api/v1/quotas/{quotaId}/disable` | 停用额度 |
| POST | `/api/v1/quotas/{quotaId}/adjust` | 额度调整 |
| POST | `/api/v1/quotas/{quotaId}/distribute` | 集团额度分配 |
| GET | `/api/v1/customers/{customerId}/quota-summary` | 客户总额度汇总 |
| GET | `/api/v1/groups/{groupId}/quota-summary` | 集团总额度汇总 |
| GET | `/api/v1/groups/{groupId}/member-quotas` | 集团成员额度汇总 |

占额/释放要求按 `referenceId` 幂等：同一业务单号重复调用不得重复扣减或释放。

示例：

```http
POST /api/v1/quotas/1/occupy
Authorization: Bearer <JWT>
Content-Type: application/json

{"amount": 500000.00, "referenceId": "LOAN-20261207-0001", "businessSystem": "LOAN_SYS", "businessType": "LOAN"}
```

### 额度使用明细接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/quotas/{quotaId}/usage-details` | 记录使用明细 |
| GET | `/api/v1/quotas/{quotaId}/usage-details` | 查询占用流水（报表下钻用） |

### 风险监控与预警接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/customers/{customerId}/risk-indexes` | 新增风险指标 |
| PUT | `/api/v1/risk-indexes/{indexId}` | 更新风险指标 |
| GET | `/api/v1/customers/{customerId}/risk-indexes` | 客户风险指标 |
| GET | `/api/v1/customers/{customerId}/risk-check` | 检查客户风险 |
| GET | `/api/v1/risk-indexes` | 全部风险指标 |
| POST | `/api/v1/customers/{customerId}/risk-warnings` | 新增风险预警 |
| PUT | `/api/v1/risk-warnings/{warningId}` | 更新风险预警 |
| GET | `/api/v1/customers/{customerId}/risk-warnings` | 客户风险预警 |
| GET | `/api/v1/risk-warnings` | 预警列表，支持 `page`、`size`、`status`、`riskLevel`、`customerId` |
| PUT | `/api/v1/risk-warnings/{warningId}/handle` | 处理风险预警 |
| POST | `/api/v1/risk-check/batch` | 批量风险检查 |

### 审批流程接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/approval-processes` | 审批列表，支持 `page`、`size`、`status`、`businessType` |
| POST | `/api/v1/approval-processes` | 启动审批流程 |
| PUT | `/api/v1/approval-processes/{processId}` | 更新审批流程 |
| GET | `/api/v1/approval-processes/{processId}` | 查询审批详情 |
| GET | `/api/v1/approval-processes/{processId}/nodes` | 查询审批节点 |
| PUT | `/api/v1/approval-nodes/{nodeId}/complete` | 完成审批节点 |

### 贷后管理接口

> 统一前缀 `/api/v1/postloan`，返回实体或 `PageResult{list,total,pageNum,pageSize}`。
> 分页参数为 `page`（从 1 开始）、`pageSize`（默认 10，最大 200）。

**总览**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/summary` | 押品覆盖、检查进度、五级分类、逾期与年审待办汇总 |

**押品台账**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/collaterals` | 分页，筛选 `customerId`、`collateralType`、`status`、`keyword` |
| GET | `/api/v1/postloan/collaterals/{collateralId}` | 押品详情 |
| POST | `/api/v1/postloan/collaterals` | 新增押品，自动生成押品编号 |
| PUT | `/api/v1/postloan/collaterals/{collateralId}` | 更新押品 |
| DELETE | `/api/v1/postloan/collaterals/{collateralId}` | 删除押品 |

**贷后检查**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/inspections` | 分页，筛选 `customerId`、`status`、`inspectionType`、`keyword` |
| GET | `/api/v1/postloan/inspections/{inspectionId}` | 检查详情 |
| POST | `/api/v1/postloan/inspections` | 新建检查计划 |
| PUT | `/api/v1/postloan/inspections/{inspectionId}` | 更新检查计划 |
| PUT | `/api/v1/postloan/inspections/{inspectionId}/complete` | 完成检查；结论为关注/风险或存在风险信号时自动生成预警 |
| DELETE | `/api/v1/postloan/inspections/{inspectionId}` | 删除检查记录 |

**五级分类**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/classifications` | 分页，筛选 `customerId`、`fiveLevel`、`status`、`keyword` |
| GET | `/api/v1/postloan/classifications/{classificationId}` | 分类详情 |
| POST | `/api/v1/postloan/classifications` | 新增分类，后端按标准拨备率自动计算拨备 |
| PUT | `/api/v1/postloan/classifications/{classificationId}` | 更新分类 |
| PUT | `/api/v1/postloan/classifications/{classificationId}/confirm` | 确认分类 |
| DELETE | `/api/v1/postloan/classifications/{classificationId}` | 删除分类 |

**逾期催收**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/overdues` | 分页，筛选 `customerId`、`collectionStatus`、`status`、`keyword` |
| GET | `/api/v1/postloan/overdues/{overdueId}` | 逾期详情 |
| POST | `/api/v1/postloan/overdues` | 登记逾期，自动计算逾期天数；超 90 天自动预警 |
| PUT | `/api/v1/postloan/overdues/{overdueId}` | 更新逾期 |
| DELETE | `/api/v1/postloan/overdues/{overdueId}` | 删除逾期 |
| GET | `/api/v1/postloan/overdues/{overdueId}/collections` | 催收记录 |
| POST | `/api/v1/postloan/overdues/{overdueId}/collections` | 新增催收记录；全额收回时自动结清 |

**额度年审**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/postloan/reviews` | 分页，筛选 `customerId`、`status`、`reviewYear`、`keyword` |
| GET | `/api/v1/postloan/reviews/{reviewId}` | 年审详情 |
| POST | `/api/v1/postloan/reviews` | 发起年审（同一额度同一年度唯一） |
| PUT | `/api/v1/postloan/reviews/{reviewId}` | 更新年审（仅草稿） |
| PUT | `/api/v1/postloan/reviews/{reviewId}/submit` | 提交审批 |
| PUT | `/api/v1/postloan/reviews/{reviewId}/approve` | 审批通过，按核定额度更新授信总量且不低于已用额度 |
| PUT | `/api/v1/postloan/reviews/{reviewId}/reject` | 审批驳回 |
| DELETE | `/api/v1/postloan/reviews/{reviewId}` | 删除年审（仅草稿） |

**业务口径**

| 项 | 规则 |
|---|---|
| 可担保额度 | 评估价值 × 抵押率（%） |
| 担保覆盖率 | 担保债权 / 评估价值 × 100% |
| 五级分类拨备率 | 正常 1%、关注 2%、次级 25%、可疑 50%、损失 100% |
| 应计提拨备 | 风险暴露 × 拨备率 |
| 逾期天数 | 逾期起始日至当前日期，未来日期按 0 计 |
| 风险联动 | 检查结论关注/风险、逾期超 90 天自动生成 `POST_LOAN` 类风险预警（同编码未处理时去重） |

### 系统管理接口（仅 ADMIN）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/system/users` | 用户列表 |
| GET | `/api/v1/system/users/{userId}` | 用户详情 |
| POST | `/api/v1/system/users` | 新增用户 |
| PUT | `/api/v1/system/users/{userId}` | 更新用户 |
| DELETE | `/api/v1/system/users/{userId}` | 删除用户 |
| PUT | `/api/v1/system/users/{userId}/password` | 重置密码 |
| GET | `/api/v1/system/roles` | 角色列表 |
| POST | `/api/v1/system/roles` | 新增角色 |
| PUT | `/api/v1/system/roles/{roleId}` | 更新角色 |
| DELETE | `/api/v1/system/roles/{roleId}` | 删除角色 |
| GET | `/api/v1/system/config` | 参数配置列表 |
| POST | `/api/v1/system/config` | 新增参数 |
| PUT | `/api/v1/system/config/{paramId}` | 更新参数 |
| DELETE | `/api/v1/system/config/{paramId}` | 删除参数 |
| GET | `/api/v1/system/logs` | 操作日志分页，`page`、`size` |
| DELETE | `/api/v1/system/logs/clear` | 清空操作日志 |

### 仪表盘接口

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/dashboard/summary` | 客户数、总额度、已用额度、待审批等汇总 |
| GET | `/api/v1/dashboard/quota-trend` | 额度趋势 |
| GET | `/api/v1/dashboard/risk-distribution` | 风险分布 |
| GET | `/api/v1/dashboard/customer-types` | 客户类型分布 |

### 报表接口（规划中）

设计文档约定的 `/reports/customer/*`、`/reports/approval/*`、`/reports/quota/*` 聚合接口尚未实现，当前前端通过上述业务接口与仪表盘接口取数。落地时在此处补充，并标注版本。

### 旧版接口

`/api/quota/*`（`QuotaController`）为早期额度操作接口，保留兼容；新接入方请统一使用 `/api/v1`。

## 额度管控平台设计说明

此项目根据银行信贷额度管控需求设计，重点关注额度管理的核心功能：

1. **额度类型管理** - 支持多种额度类型（授信、产品、担保、临时）
2. **实时额度控制** - 高性能的额度查询与占用释放
3. **额度分配与调剂** - 灵活的额度分配策略和调剂机制
4. **额度动态调整** - 支持自动和手动额度调整
5. **高并发处理** - 基于Redis的分布式锁机制
6. **交易记录** - 完整的额度变动记录
7. **风险控制** - 多维度的风险控制和预警机制
8. **集团额度管理** - 支持集团额度与成员额度的层级关系管理
9. **额度启停控制** - 支持额度的启用和停用功能
10. **额度预占机制** - 支持业务预约和锁定功能
11. **审批流程管理** - 完整的审批流程生命周期管理
12. **用信申请管理** - 完整的用信申请流程管理
13. **客户关联方管理** - 客户关联方信息管理
14. **风险监控预警** - 实时风险监控和预警机制

## 项目架构

本项目采用分层微服务架构设计，主要包括以下几个层面：

### 系统架构图
```
┌─────────────────────────────────────────────────────────────┐
│                        表现层 (Presentation Layer)          │
│                     (Controller/Rest API)                   │
├─────────────────────────────────────────────────────────────┤
│                        业务逻辑层 (Business Logic Layer)    │
│                    (Service/Business Logic)                 │
├─────────────────────────────────────────────────────────────┤
│                        数据访问层 (Data Access Layer)       │
│                      (Repository/DAO/MyBatis)               │
├─────────────────────────────────────────────────────────────┤
│                        数据存储层 (Data Storage Layer)      │
│                    (MySQL/Redis/External Services)          │
└─────────────────────────────────────────────────────────────┘
```

### 各层详细设计
请参阅 [LAYER_DESIGN_DOCUMENTATION.md](LAYER_DESIGN_DOCUMENTATION.md) 了解各层的详细设计说明。

### 微服务模块
- 统一额度管控服务
- 风险监控服务
- 审批流程服务
- 客户信息服务

## 快速启动

### 方式一：使用启动脚本（推荐）
```bash
cd ~/workspace/credit-quota-management-platform
./start.sh
```

### 方式二：手动启动
1. 确保安装了Java 17+, Maven 3.6+, MySQL 8.0+, Redis
2. 配置application.properties中的数据库连接信息
3. 执行数据库初始化脚本：`mysql -u root -p credit_quota_db < src/main/resources/db/schema.sql`
4. 运行 `mvn spring-boot:run` 启动应用

### 方式三：Docker部署
```bash
cd ~/workspace/credit-quota-management-platform
docker-compose up -d
```

## 验证启动

启动后运行验证脚本：
```bash
./verify.sh
```

## 详细启动指南

请查看 [STARTUP_GUIDE.md](STARTUP_GUIDE.md) 获取详细的启动步骤和故障排查指南。