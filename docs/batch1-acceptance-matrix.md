# Batch 1 验收矩阵与回归验证报告（PR-8 收口）

- **目标分支**：`feat/batch1-pr8-demo-mapping-regression`（基于 `main`，PR-0 ~ PR-7 已合入）
- **核心约束**：
  1. `spring.sql.init.mode` 保持 `never`，**严禁执行** `src/main/resources/db/migration_to_optimized_schema.sql`。
  2. 金额单位全仓统一为**元（`DECIMAL(20,2)`）**，前端仅在展示层按 `1e4` / `1e8` 格式化。
  3. 基准大盘 **7 户 / 总额 9.89 亿 / 已用 2.56 亿** 原地映射 5 类典型户，**0 偏差**，不破坏原有 `generate`/`reset`，不污染 `SIM_` 隔离数据。

---

## 一、Railway 线上部署与验收前置步骤

1. **先库后码（必须按序执行，全部幂等可重入）**：
   - 在 Railway MySQL 控制台先执行 `src/main/resources/db/migrations/V001__p0_schema.sql`（如尚未执行）。
   - 再执行 `src/main/resources/db/migrations/V002__backfill_quota_defaults.sql`，为存量 `t_credit_quota` 行幂等回填四元账本默认列（`exposure_limit_amt`、`nominal_occupied`、`confirmed_nominal`、`exposure_occupied`、`confirmed_exposure`、`available_exposure`、`cumulative_drawn_nominal`、`cumulative_drawn_exposure`、`revolving_type`、`mitigant_mode`、`risk_category`、`version`）。
   - 核对脚本末尾输出的只读对账 `SELECT` 结果，确认：
     - `diff_limit = 0.00`（`SUM(exposure_limit_amt) == SUM(total_quota)`）
     - `diff_occupied = 0.00`（`SUM(exposure_occupied) == SUM(used_quota)`）
     - 大盘 **9.89 亿 / 2.56 亿口径 0 偏差**。
2. **可选演示开关（仅验收/演练环境）**：
   - 生产默认 `APP_SIMULATOR_ENABLED=false`（Fail-Closed）。
   - 如需在演练台在线触发受控代签回放（如 `TC-14`/`TC-15`），可临时在 Railway 后端环境变量开启 `APP_SIMULATOR_ENABLED=true`，验收完成后建议关闭并调用重置接口（仅清理 `SIM_` 前缀日志，绝不影响基准大盘）。
3. **HMAC 入站验签**：
   - 如需联调外部入站接口 `/api/v1/inbound/**`，需配置独立客户端密钥环境变量（例如 `APP_INBOUND_HMAC_CLIENTS_CORE_BANK=<secret>`），未配置一律 Fail-Closed 返回 `401`。

---

## 二、7 户 5 类典型户原地映射（`DemoDataService`）

`DemoDataService.status()` 在不改写数据库余额、不破坏 `generate`/`reset`、不污染 `SIM_` 隔离数据的前提下，原地为每笔额度节点附加 `archetypeCode` / `archetypeTag` / `archetypeDesc` / `archetypeScenario`，并在顶层返回 `archetypes` 汇总：

| 典型户编码 | 标签 | 判定依据（只读映射） | 对应验收场景 |
| --- | --- | --- | --- |
| `NORMAL_REVOLVING` | 正常循环户 | 循环授信、无超占与冻结锁死（默认兜底） | `TC-01` 常规预检放行与循环还款恢复 |
| `NON_REVOLVING_PROJECT` | 非循环项目贷户 | `revolvingType=NON_REVOLVING`，或产品/子类型含固定资产/项目 | `TC-09` 还款不恢复 vs 放款前释放恢复 |
| `LOW_RISK_MITIGANT` | 低风险缓释抵扣户 | `riskCategory=LOW_RISK` / `mitigantMode=POOL_NETTING` / 含保证金或缓释抵扣 | `TC-02` / `TC-04` / `TC-05` / `TC-06` |
| `LIMIT_REDUCTION_LOCKED` | 减额超占锁死户 | `overLimit` / 超限额 > 0 / `usedQuota >= totalQuota` | `TC-12` 减额超占锁死与压降前禁解锁 |
| `MULTI_SOURCE_LOCKED` | 多源冻结锁桶户 | `quotaStatus=FROZEN` 或 `frozenQuota > 0` | `TC-13` 多源独立锁桶各解各的锁 |

单测：`DemoDataServiceArchetypeTest#statusMapsFiveTypicalArchetypesWithoutMutatingBalances`

---

## 三、全量验收矩阵（TC-01 ~ TC-18 + TC-FX + TC-09 补充）

| 用例编号 | 场景与核心断言 | 实现类 / 接口 | 单测类与用例方法 | 线上验收步骤 |
| --- | --- | --- | --- | --- |
| **TC-01** | 正常循环户预检放行，持久化 `t_precheck_snapshot` 并返回 `snapshotNo`，零副作用 | `PreflightCheckService`、`PreflightCheckController`（`POST /api/v1/quotas/preflight-check`） | `PreflightUpgradeTest#tc01_normalPass_persistsSnapshotAndReturnsSnapshotNo`、`PreflightCheckServiceTest#testPassWithoutAnySideEffect` | 登录预检工作台选择正常循环户发起试算，确认返回放行与快照号，且余额无变化 |
| **TC-02a** | 敞口不足阻断（`UQMS-B001`），反推破局方案提示补足保证金 500 万 | `PreflightCheckService`、`RescuePlanSolver` | `PreflightUpgradeTest#tc02a_exposureInsufficient_blocksWithB001AndRescueAddMargin500Wan`、`RescuePlanSolverTest#tc02a_exposureShortfall_returnsAddMarginFiveMillion` | 在预检工作台输入超敞口金额，核对阻断码与补保证金破局建议卡片 |
| **TC-02b** | 低于最低保证金比例阻断（`UQMS-B023`），反推补足差额 1,000 万 | `PreflightCheckService`、`RescuePlanSolver` | `PreflightUpgradeTest#tc02b_minMarginRatioBreach_blocksWithB023AndRescueAddMargin1000Wan`、`RescuePlanSolverTest#tc02b_minMarginRatioBreach_returnsAddMarginTenMillion`、`RescuePlanSolverTest#tc02a_and_tc02b_combined_returnsMaxMarginDeficit` | 输入低于最低保证金比例的预检请求，核对 `UQMS-B023` 与综合最大差额提示 |
| **TC-03** | 指定 `expectedBasisMode` 口径试算返回有条件放行（`CONDITIONAL_PASS`） | `PreflightCheckService`、`ExposureBasisMode` | `PreflightUpgradeTest#tc03_withExpectedBasisMode_returnsConditionalPass` | 在 `/preflight` 切换敞口口径开关，核对有条件放行提示 |
| **TC-04** | 低风险缓释净额全量覆盖为 `0`（失效/司法查封）产出 `COLLATERAL_BREACH` 缺口 | `MitigantSyncService`、`InboundIntegrationController` | `MitigantSyncServiceTest#tc04_netOverwriteZeroTriggersCollateralBreach` | 通过入站缓释同步将净额覆盖为 `0`，确认生成缺口与 `COLLATERAL_BREACH` 锁定候选 |
| **TC-05** | 跨币种缓释折算与折扣率：`USD 300万 × 7.20 × (1 - 0.03) = 20,952,000.00`，超额记为溢出 | `MitigantSyncService` | `MitigantSyncServiceTest#tc05_crossCurrencyHaircutAndCappedDeduction` | 调用缓释同步接口提交外币保证金，核对 `net_cny_amt` 与超额缓释金额 |
| **TC-06** | 一担保多笔分摊总量守卫：未超净额成功，累计超净额拒 `UQMS-B022` | `MitigantSyncService` | `MitigantSyncServiceTest#tc06_allocationWithinLimitSucceeds`、`MitigantSyncServiceTest#tc06_totalAllocationGuardRejectsB022` | 对同一缓释记录分两笔分摊，验证超额时返回 `UQMS-B022` |
| **TC-07** | 一般押品（房产抵押/股权质押）拒入缓释池（`UQMS-B020`）；5 类低风险白名单放行 | `MitigantSyncService`、`CollateralList.vue`（顶部口径提示） | `MitigantSyncServiceTest#tc07_generalCollateralRejectedB020`、`MitigantSyncServiceTest#tc07_allFiveLowRiskWhitelistTypesAllowed` | 打开贷后押品台账确认顶部口径提示条；入站提交一般押品确认拒 `UQMS-B020` |
| **TC-08** | 同额度节点 `PER_CONTRACT` 与 `POOL_NETTING` 模式混用拒 `UQMS-B021` | `MitigantSyncService`、`MitigantMode` | `MitigantSyncServiceTest#tc08_modeConflictRejectedB021` | 对同一节点混推两种缓释模式，确认返回 `UQMS-B021` |
| **TC-09（含补充）** | **非循环额度（`NON_REVOLVING`）释放与还款语义分离**：实占后正常还款（`REPAY`）**不恢复**可用额度并保留 `cumulative_drawn_*`；放款前预占撤单/超时释放（`RELEASE` / `EXPIRE_RELEASE`）**必须恢复**可用额度且**不计入** `cumulative_drawn_*` | `UnifiedCreditServiceImpl`、`LedgerSupport`、`MaintenanceService` | `LedgerEngineTest#tc09_nonRevolvingRepayDoesNotRestoreAvailableButPreOccupyReleaseDoes`、`MaintenanceServiceTest#releaseExpiredPreOccupies_releasesFrozenAmount` | 对非循环项目贷户分别执行「实占→`REPAY`」与「预占→`RELEASE`」，核对可用敞口与累计提用字段差异 |
| **TC-10** | 并发扣减防超占与先锁后事务（按 `quotaId` 升序加锁、逆序释放、watchdog 续期、乐观锁冲突回滚 `UQMS-B024`） | `UnifiedCreditServiceImpl`、`ScheduledTasks` | `LedgerEngineTest#lockBeforeTransaction_ascendingAcquireAndReverseReleaseWithWatchdog`、`LedgerEngineTest#optimisticLockConflictReturnsB024AndMarksRollback`、`LedgerEngineTest#concurrentOccupyPreventsOverAllocation`、`LedgerEngineTest#scheduledTasksUsesDistributedAntiDuplicateLock` | 检查压测/并发场景下无超占与无死锁，且 `t_credit_ledger_txn` 只追加无篡改 |
| **TC-11** | 六大账本不变量校验与只追加流水一致性 | `LedgerSupport`、`CreditLedgerTxn` | `LedgerEngineTest#sixInvariantsDetectViolations` | 执行 `V002` 对账校验 SQL，核对 `diff_limit = 0.00`、`diff_occupied = 0.00` |
| **TC-12** | 减额超占锁死：触发 `LIMIT_REDUCTION_LOCK`，写入 `nominalOverLimitAmt`，可用额清零，禁止未压降前解锁恢复 | `LockBucketService` | `LockBucketServiceTest#tc12_limitReductionOverOccupiedLocksNodeAndBlocksRestore` | 选择减额超占锁死户，确认状态锁死且未压降前解锁请求被拦截 |
| **TC-13** | 多源冻结锁桶：全部 7 类锁源独立加解锁，仅在活跃锁清零且未超占时恢复 `ACTIVE` | `LockBucketService`、`LockSource` | `LockBucketServiceTest#tc13_independentMultiSourceLocksOnlyRestoreWhenAllCleared`、`LockBucketServiceTest#allSevenLockSourcesSupported` | 在多源冻结锁桶户上仅解其中 1 把锁，确认节点仍锁定；全部清零后确认恢复 `ACTIVE` |
| **TC-14** | 入站幂等防重：重复 `eventId` 直接重放已持久化响应，不重复扣减 | `InboundEnvelopeService`、`InboundIntegrationController`、`DemoController`（`SIM_` 演练） | `InboundEnvelopeServiceTest#shouldReplayCachedResponseOnDuplicateEventId_TC14`、`DemoSimulatorTest#shouldReturnPlaybooksDispatchWithSimPrefixAndResetOnlySimLogsWhenEnabled` | 开启 `APP_SIMULATOR_ENABLED=true` 后在演练台重复派发 `TC-14`，确认事件带 `SIM_` 前缀且幂等重放 |
| **TC-15** | 入站防乱序：低版本号旧事件被忽略（Stale Version），不覆盖新状态 | `InboundEnvelopeService` | `InboundEnvelopeServiceTest#shouldIgnoreOutOfOrderStaleVersion_TC15` | 先推高版本事件再推低版本事件，确认状态保持高版本结果 |
| **TC-16** | 缓释先到暂挂：未绑定 `quotaId` 时落库 `PENDING_MATCH`，不丢失消息 | `MitigantSyncService` | `MitigantSyncServiceTest#tc16_mitigantArrivesFirstPendingMatch` | 入站推送无 `quotaId` 的缓释消息，确认状态为 `PENDING_MATCH` |
| **TC-17** | 入站 HMAC-SHA256 验签与 Fail-Closed 安全守卫（缺头/超 5 分钟/篡改签名/篡改报文/未知来源一律 `401`，演练开关关闭一律拒） | `HmacInboundAuthFilter`、`DemoController`、`AuthFilter` | `HmacInboundAuthFilterTest`（9 条用例）、`DemoSimulatorTest#shouldFailClosedWhenSimulatorDisabled` | 未带签名直连 `/api/v1/inbound/**` 确认返回 `401`；`APP_SIMULATOR_ENABLED=false` 时调用演练派发确认拒答 |
| **TC-18** | 预检引擎 Fail-Closed：DB 超时/异常强制阻断返回 `UQMS-S003`，核对单导出 HTML/CSV/JSON 转义防 XSS/公式注入 | `PreflightCheckService`、`PrecheckExportService`、`AiFactsBuilder` | `PreflightUpgradeTest#tc18_failClosed_onDbTimeoutOrException_forcesBlockWithS003`、`PrecheckExportServiceTest`（3 条用例） | 模拟异常确认不静默放行；导出核对单确认 HTML 转义、CSV 含 BOM 且公式前缀已中和 |
| **TC-FX** | 当日牌价 `t_fx_rate` + `APPROVAL` / `CUSTOMER` / `GROUP` 三维重算 + `FX_REVAL_BREACH` 缺口锁定与汇率回落解锁候选 | `FxRevalService`、`FxRevalController`（`POST /api/v1/quotas/fx-recalculate`）、`FxRateMapper` | `FxRevalServiceTest`（`getEffectiveRateCnyAndMissing`、`customerDimensionRevalAndBreachDetection`、`approvalDimensionIdempotentNoOp`、`groupDimensionUnlockCandidateWhenRateDrops`）、`FxRevalControllerTest`（2 条用例） | 在额度列表点击「按最新牌价重算」分别选择 `APPROVAL` / `CUSTOMER` / `GROUP`，验证缺失/非法维度拒答、升值超限触发 `FX_REVAL_BREACH`、回落产出解锁候选 |

---

## 四、回归验证命令

```bash
# 1. 后端全量单元测试（要求 0 failures / 0 errors / 0 skipped）
mvn -B test

# 2. 前端核心算法单测（要求退出码 0）
cd frontend && node tests/quotaCalc.test.mjs

# 3. 前端生产构建（要求退出码 0，0 编译错误）
cd frontend && npm run build
```

> 实际回归结果数字见本 PR 描述及交付说明。
