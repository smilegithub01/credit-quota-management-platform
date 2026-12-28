# 批 1 · AI 事实校验与未启用入口

- 分支 `fix/batch1-ai-fact-gate-20261228`
- 基线 `main` 与 `origin/main` 均为 `575310d801898bfcb85099d63dd55f4805e2d25a`。交接文档中的 `f352edd` 为其直接父提交。按要求从当前 main 建分支。
- 范围仅限 HANDOFF-20261228.md 批 1 的四项。不改生产数据、部署配置和工作流。

## 首轮验证记录（UTC）

- 2026-12-28 11:00:41，`mvn -B test` 首轮通过，290 项，失败、错误、跳过均为 0。
- 前端未改源码。`node tests/quotaCalc.test.mjs` 通过 6/6 组。默认构建与显式 ledger 构建输出到临时目录，均成功，分别为 `ca97571c6e79a53d` 和 `b566a1c7176a5af1`。存在既有格式与包体积等警告。
- 2026-12-28 11:01:11，Playwright / Chromium 161 在本地 ledger 构建上完成登录、工作台、规则管理、白名单临时豁免策略「查看」点击。登录及业务 API 用本地夹具，规则行按 V011 的 `WHITELIST_TEMP_BYPASS` 配置。页面显示「需运维复核」「停用」，从 `#/rules` 转至 `#/approval`，可见演示标识，未出现同步按钮，发往 exemptions 的请求数为 0。
- 2026-12-28 11:01:36，本机 127.0.0.1:32885，隔离 Tomcat 11 + Spring MVC 加载实际入站控制器与全局异常处理器，无数据库连接、无外部鉴权过滤器。POST `/api/v1/inbound/exemptions/sync` 传空对象得到 HTTP 404「接口不存在」。对照 POST `/api/v1/inbound/approvals/sync` 无请求体返回 HTTP 400，参数绑定前后均未进入业务写入。此证据仅覆盖本地应用路由，未探测生产网关。

## 实现与复核

- 未知客户由 `AiFactsBuilder` 先查客户表。显式客户编号、页面客户编号、问题中的客户编号冲突时拒答。普通和流式解读均在模型配额扣减前停止。草稿及洞察复用相同查户逻辑，查无此户走业务异常。
- 普通解读和 SSE 仅从请求上下文取客户定位与规则检索页面，不透传金额、结论、规则明细或分类。按客户读取额度，并用 `CanonicalTotalService.compute` 返回的同一份余额构造主指标和四元字段。未指定客户时使用工作台汇总。模板注明服务端快照，缺失预检信息时提示核对原文。SSE 缓存生成片段，通过核验后才发送 delta。
- 普通解读、流式解读和审查草稿均使用实体、预警分类和数字校验。模型数值必须绑定对应指标、单位和精确值。独立的报表数字校验保留同字段万、亿及百分比舍入兼容。无法绑定的自然语言表述可能触发保守降级。
- 选择下线未启用的豁免同步桩，保留既有白名单策略通往运维复核的独立路径。无前端源码变更。
- 第 1 轮复核补齐独立数字校验、分类数据缺失及重试复用快照的用例。2026-12-28 11:04:41 UTC，`mvn -B test` 通过 294 项，失败、错误、跳过均为 0。
- 第 2 轮复核补齐缺少预警类型、同字段别名与草稿实体校验，修正账本公式说明。2026-12-28 11:06:52 UTC，`mvn -B clean package` 成功，295 项通过。11:07:10 UTC 对相同源码再执行 `mvn -B test`，295 项，0 失败、0 错误、0 跳过。未使用第 3 轮自修。
- `git diff --check` 通过。构建产物、原始任务提示和交接文档不随提交推送。

## 交付版本与改动文件

- 分支 `fix/batch1-ai-fact-gate-20261228`
- 实现及测试提交 SHA 为 `4201a96e4702e827ffc8100f409de351da35cdd2`。后续记录提交只添加本文件。可用 `git log -1 --format=%H -- NOTES-batch1.md` 获取记录提交 SHA。
- 相对基线共 18 个文件，含本记录。M 表示修改，A 表示新增。

- M `src/main/java/com/bank/creditquota/controller/InboundIntegrationController.java`
- M `src/main/java/com/bank/creditquota/dto/AiExplainRequestDTO.java`
- M `src/main/java/com/bank/creditquota/service/AiChatStreamService.java`
- M `src/main/java/com/bank/creditquota/service/AiDraftReviewService.java`
- M `src/main/java/com/bank/creditquota/service/AiExplainService.java`
- A `src/main/java/com/bank/creditquota/service/AiFactBindings.java`
- M `src/main/java/com/bank/creditquota/service/AiFactVerifier.java`
- M `src/main/java/com/bank/creditquota/service/AiFactsBuilder.java`
- M `src/main/java/com/bank/creditquota/service/AiNumberVerifier.java`
- A `src/test/java/com/bank/creditquota/controller/InboundExemptionsRouteTest.java`
- M `src/test/java/com/bank/creditquota/service/AiChatStreamServiceTest.java`
- M `src/test/java/com/bank/creditquota/service/AiExplainServiceTest.java`
- A `src/test/java/com/bank/creditquota/service/AiFactGateTest.java`
- M `src/test/java/com/bank/creditquota/service/AiFactVerifierTest.java`
- M `src/test/java/com/bank/creditquota/service/AiInsightServiceTest.java`
- M `src/test/java/com/bank/creditquota/service/AiNumberVerifierTest.java`
- M `src/test/java/com/bank/creditquota/service/PreflightUpgradeTest.java`
- A `NOTES-batch1.md`

## Done Checks 逐项自检

1. **未知客户前置拒答，本地通过。** `AiFactGateTest.unknownOrConflictingCustomerNeverBuildsFactsOrCallsModel` 覆盖 CUST9999 出现在问题或页面、编号冲突、SSE 和草稿。回环 HTTP 模型收到 0 次请求，额度、预警和工作台读取 0 次，配额仍为 5/5。SSE 无 facts 或 delta，返回 UNKNOWN_ENTITY。
2. **伪造 contextData，本地通过。** MockMvc 调用 POST `/api/v1/ai/explain`。伪造值 `987654321.23` 同时写入多个金额字段和嵌套规则，模型请求未含该值。即使模型替身主动输出该金额，完整 HTTP 响应体含元数据均无该值，标记 NUMBER_MISMATCH。无密钥降级同样只展示服务端账本。测试同时覆盖伪造预警分类和流式请求。
3. **字段、单位、缺分类及流式闸门，本地通过，远端 CI 待验证。** `AiFactVerifierTest`、`AiNumberVerifierTest` 和 `AiFactGateTest` 覆盖字段互换、错单位、符号、舍入、阈值、错误占位符、缺失或不完整的分类以及草稿虚构实体。跨片段拼成错误可用额的 SSE 响应未发送任何 delta。两次模型回答均错时降级，客户和账本各读取 1 次。
4. **豁免同步入口下线，本地通过。** 前端真实页面点击证据见首轮记录。自动化 `InboundExemptionsRouteTest` 断言旧路径没有处理器。11:07:23 UTC 使用最终代码在 127.0.0.1:42539 重做独立 HTTP 探活，旧路径 404，对照路径 400。未改正常运维复核。
5. **正常客户同刻对照，本地通过。** `AiFactGateTest.validCustomerUsesOneLedgerSnapshot` 在 11:07:10 UTC 完成的测试批次中使用同一次只读查询，包含 ACTIVE 父行、子行、冻结行和过期行。限额 1,000.00 元，名义 300.00 元，缓释 50.00 元，冻结占用 40.00 元。旧存储余额 999.00 元未入模型提示。正常回答来源为 llm，调用本地模型替身 1 次。相同夹具也核对了降级模板。

| 对照项 | 同次账本快照 | 解读 | 结果 |
| --- | --- | --- | --- |
| 客户编号 | CUST0001 | CUST0001 | 一致 |
| 可用 | ¥710.00 | ¥710.00 | 一致 |
| 已用 | ¥250.00 | ¥250.00 | 一致 |

## 阻塞点和边界

- 本地批 1 无未通过项。`.github/workflows/ci.yml` 的自动触发条件为 main 推送或目标为 main 的 PR，也支持手动触发。仅推功能分支不触发该 CI。当前环境没有可用的 GitHub Actions 调用工具或 API 授权，未创建 PR，不能据此判定远端 CI 已绿。
- 测试采用真实服务代码、模拟只读 Mapper 与本地模型替身。浏览器使用本地前端构建与测试 API 数据。未连接生产库、真实模型或生产网关。实际部署验收及合并由交接方负责。
- 仅处理批 1。批 2 的明细与汇总同源、预检等未纳入本次验收。未改生产数据、模型、口令、部署配置或工作流，未合并 main。
