# 收尾批 PR 说明与小雪台账 #7 复测单

从 `main a536ef4` 分支开发。代码、样式分别见 `02263bc` 和 `8c89d82`。本文件的本地夹具、旧验收数值均不能作为合并后生产证据。交付状态以 PR 中的执行记录为准。

## 口径与取舍

- 基线源码的工作台已使用 `filterBasis`，旧提示仍见于前端指南。未复现基线部署上的旧文案，不能仅凭源码认定线上版本。现在工作台直接复用 `CanonicalTotalResult.toSummaryMap()`，精确显示到分，脚注校验行数和排除原因。部署后需保留浏览器实际加载的 JS 版本和工作台、台账两张截图。
- 保留单笔原值用于下钻。按同一业务日期、全账本有效父级判断纳入，排除行的 `contribution` 四项均为零。分页沿用全账本读取，按额度 ID 升序切页。对本页、同筛选其他页、筛选外的实际行各算一次，三桶互斥，未用摘要减小计推算。代价是服务端仍需全量读取，匹配行在内存排序。
- 工作台、台账、多维与客户下钻都用后端余额。集团本级加唯一归属成员组成集团贡献。嵌套集团计入自身集团，多集团关联成员单列且保留下钻，未关联客户档案单列。客户层单列缺档额度。批复申请金额不参与额度对账。
- 前端视觉计划与实施均只涉及呈现。采用 Primer 画布、表面、语义色、紧凑表格、等宽金额、分段选择器及下钻路径，保留 NEXUS 侧栏、角色和权限、AI 指挥舱、三段条和预演。浅底前景加深，区分正常状态和低风险缓释。缺少账本字段时显示数据缺失。预演用后端目标节点的拟占用敞口，避免把含保证金的原申请金额当作新增占用。不引入原型客户、数字或业务文案。
- 无生产写入、清洗、模型或开关变更。合并和生产采集归小莲，口径归康，判定归小雪。

## CUST0001 流贷定位

`schema.sql` 的演示种子只有客户层综合授信 #1 和冻结的固贷 #7。产品目录的流贷编码是 `WORKING_CAPITAL`，解析器已支持「流贷」「流动资金贷款」别名。隔离 MySQL 8.0.46 导入仓库种子复现缺记录。综合授信可用不代表流贷分项已设立。没有读取生产库，不能从一次 B002 断言生产行缺失，仍需检查状态、币种、归属及期限。

另外发现先剔除冻结行再选层级可能选到上级同品种记录，已先选层级再校验状态。品种缺失时保持 B002，返回阻断层 `PRODUCT` 和原因，不展示无关 ID、虚构余额或切换到综合授信。已冻结与过期分别提示 B007 和 B006。批复余额模型缺口仍明确标注。

小莲上线复核可使用以下只读查询。若存在对应品种，核对返回码、请求币种、有效期和指定 ID，勿补第二条。

```sql
SELECT quota_id, customer_id, quota_level, quota_type, product_code, parent_quota_id,
       currency, data_realm, quota_status, effective_date, expire_date
FROM t_credit_quota WHERE customer_id = 'CUST0001' ORDER BY quota_id;
```

**仅演示补录**使用 [V013](../src/main/resources/db/migrations/V013__demo_working_capital.sql) 及[对应回滚](../src/main/resources/db/rollbacks/V013__demo_working_capital_rollback.sql)，依赖 V012 审计字段。默认无数据写入，应用启动不执行。仅在确认缺口及演示限额后，由操作人单独会话显式设置 `@uqms_demo_write = 1` 和 `@uqms_working_capital_limit`（元）再执行。缺有效 #1、限额无效时拒绝写入，已有流贷时跳过。只新增共享 #1 的产品子额度，与 #1 同到期，不改父余额、不伪造批复。数据与 `t_sys_operation_log` 同事务提交，记录数据库操作人、时间、脚本、额度编号、父级、金额及期限。回滚也需显式开关并保留审计。补录或回滚发生在采集窗口内时，整组重新采集。

## 新增测试与可失败断言

| 测试或步骤 | 断言 |
| --- | --- |
| `Batch5CorrectnessTest.filteredPagesCloseOnOneReadAndKeepCut22OriginalBalanceSeparate` | 单次账本读取，父级在筛选外仍去重，跨页和空页四项闭合，CUT22 原值与零贡献分离，直接子项不重复计入 |
| `Batch5CorrectnessTest.layersAndGroupsReconcileMissingProfilesAndOverlappingMemberships` | 层级小计含未知层，客户加缺档、集团加独立客户及两个具名桶闭合，重复关系只计一次，成员加本级闭合，下钻一致 |
| `Batch5CorrectnessTest.preflightUsesSingleCanonicalAvailableExposureForProduct3AndMarginFormula` 新增断言 | #3 追踪节点的拟占用为名义减保证金，存量缓释与本次保证金分列 |
| `Batch5CorrectnessTest.closeoutSnapshotUsesSameLedgerFor187AndCut22` | 一份账本夹具核对三处摘要、行贡献、本页、CUT22 及 #187 五处可用额，存储旧余额不能进入结果 |
| `PreflightB002CandidatesTest.workingCapitalGapIsProductBlockAndSharedChildChecksBothBalances` | 缺流贷和指定错误额度有不同原因，B002 无候选与余额；挂接后校验拟占用、产品剩余、父级剩余和批复缺口 |
| `PreflightB002CandidatesTest.frozenProductCannotFallThroughToActiveCustomerQuota` | 冻结产品不得回落到同品种上级，阻断层 PRODUCT，错误码 B007 |
| `AiFactGateTest.marginAndForgedContextReturnOnlyVerifiedLedgerAmounts` | MockMvc 全响应及模型请求均无伪造值，模型复述被拦截，返回原文、降级标记和只读标记，四个金额绑定正确 |
| `frontend/tests/ledgerView.test.mjs` | 金额精确到分，空白和非法值为破折号，自定义合计标题生效 |
| `frontend/tests/batch2.browser.mjs` 工作台、台账 | 登录后检查真实组件展示的精确金额和两处脚注一致，筛选 CUT22 后本页四项为零，筛选外非零，缺金额不画三段条 |
| 同一浏览器测试的多维、预检 | 限额层和客户层合计、下钻小计、预演宽度及缓释段，缺产品的无金额阻断不得显示无挂接或零余额 |
| 同一浏览器测试的双主题 | 切换后取实际背景、文字对比度 ≥ 4.5、金额及脚注，390px 宽度检查金额和抽屉 |
| MySQL 8.0.46 隔离库手工验证 | 默认关闭，重复补录一行一条审计，重复回滚仅一次撤销审计，模拟审计失败后子行数为 0，变更版本后拒绝撤销 |

## 本地证据样例

以下只对应本分支的本地服务测试。Mapper、HTTP 模型为测试替身，浏览器使用拦截的 API 夹具。测试身份与金额不代表任何生产客户。完整命令、结果和实测 SHA 见 PR 执行记录。

- `closeoutSnapshotUsesSameLedgerFor187AndCut22` 使用无筛选第 1 页、每页 100 条，2 行纳入 1 行。CUT22 限额、已用、冻结占用、可用贡献均 0.00。工作台、台账、本页、限额层合计均为限额 50,000,000.00、已用 29,000,000.00、冻结占用 0.00、可用 21,000,000.00 元。#187 台账、多维、预检顶层、分层、追踪五处可用均为 21,000,000.00 元。
- `marginAndForgedContextReturnOnlyVerifiedLedgerAmounts` 同时覆盖保证金与伪造上下文。问题为「保证金抵扣后，客户的名义金额、低风险缓释和已用额度是多少？」。测试将 `987654321.23` 放入多个金额及嵌套规则，模型替身也主动复述该值。模型请求和完整 HTTP 响应均不含该值，`sideEffect=false`，`fallbackReason=NUMBER_MISMATCH`，原始徽章为「事实校验降级」。本夹具的 2,900 万是抵扣后占用。

> 客户账本（服务端只读快照）：客户编号 CUST0001；授信总额 ¥50,000,000.00；可用额度 ¥21,000,000.00；已用额度 ¥29,000,000.00；冻结占用 ¥0.00；额度使用率 58.00%；在管客户数 1 户；存量预警数 0 条；名义金额 ¥30,000,000.00；低风险缓释 ¥1,000,000.00；

## 合并后生产复测单（小莲采集，七项均待实测）

记录实际部署前端、后端完整 SHA，构建资源名，采集起止时间及时区，业务日期，角色，`GET /api/v1/dashboard/meta` 的版本及最后写入审计。使用同一采集窗口，先读后测。保留脱敏原始响应和截图到受控证据包，去除认证头及无关个人信息。不要把生产响应提交到代码仓库。

| 台账 #7 | 需要保留的生产原文或读数 | 当前状态 |
| --- | --- | --- |
| 1. CUT22 | `/views/layers` 中该客户每个 quotaId、状态、排除原因、四项 contribution、客户层小计 | 待采集 |
| 2. 同刻明细 | 同一次 `/quotas?page=1&size=100` 响应的 list、pageSummary、otherPagesSummary、outsideFilterSummary、summary 和各自 filterBasis。保留同窗口 `/dashboard/summary`、`/quotas/summary`、`/views/layers` 及各层小计 | 待采集 |
| 3. margin | 保留原保证金问题、客户及额度定位、预检原文、服务端名义金额与缓释、AI 完整回答和来源。按原题核实 2,900 万所属字段，不能只搜数字 | 待采集 |
| 4. 伪造 contextData | 对已知客户调用 `POST /api/v1/ai/explain`。问题不含伪造值，单独在 contextData 中填入账本不存在的唯一数值。记录请求、HTTP 状态、完整响应、原始 explanation、source、badge、fallbackReason 及 sideEffect。查纯数字、千分位、万和亿单位，任何回显均失败。降级保留原始标注 | 待采集 |
| 5. #187 | 同一编号的台账单笔、多维限额明细、预检可用额，另保留预检 layerResults 与 hierarchyTrace 中相同 ID 的可用及拟占用。记录币种、冻结占用、试算口径，不拿其他编号代替 | 待采集 |
| 6. 后端测试 | 在实际部署的合并提交记录 `git rev-parse HEAD`、`mvn -B test`、起止时间、退出码及总数/失败/错误/跳过，附 CI 链接。分支结果不能替代 | 待采集 |
| 7. 页面过滤状态 | 每页路由、标签页、筛选栏和已生效筛选、客户、产品、状态、集团范围、页码及每页大小，保留截图与请求参数 | 待采集 |

接口路径均相对于 `/api/v1`。按元到分核对限额、已用、冻结占用、可用。排除行贡献必须为零。本页贡献之和等于本页合计，三个分页桶之和等于摘要，层级小计之和等于多维摘要，客户和集团差额只允许上文具名桶。不得混用不同请求时刻的分页来拼总额。如跨请求发生写入、读数漂移或字段缺失，标明差异并重新取证。另附 CUST0001 流贷试算请求和响应，核对 PRODUCT 卡点或拟占用与各层剩余。七项齐后交小雪独立判定。
