# UQMS 前端开发指南

[项目首页](../README.md) · [本地环境与首次登录](../STARTUP_GUIDE.md) · [导航与权限](#导航与权限) · [页面与组件](#页面与组件) · [验证清单](#验证清单)

前端使用 Vue 3、Element Plus、Vue Router 4、Vuex 4 和 ECharts 5。构建入口为 **Vue CLI 5**，开发代理和静态资源路径由 [vue.config.js](vue.config.js) 控制。依赖范围见 [package.json](package.json)，实际安装版本见 [package-lock.json](package-lock.json)。

| 浅色账本 · 集团额度查询 | AI 指挥舱 · 只读解读 |
| :---: | :---: |
| [![多维查询中的集团、成员和产品额度树](../docs/screenshots/quota-hierarchy.jpg)](../docs/screenshots/quota-hierarchy.jpg) | [![深色工作台与右侧停靠的智能协驾](../docs/screenshots/ai-copilot.jpg)](../docs/screenshots/ai-copilot.jpg) |

截图使用本地样例数据。右图展示未配置模型密钥时的规则模板回复。设计参考见 [NEXUS 交互原型](../docs/prototype/uqms-ai-prototype.html)和[界面重构原型](../docs/prototype/uqms-ui-redesign.html)。

## 本地开发

先按[启动指南](../STARTUP_GUIDE.md)启动后端并初始化账号。建议使用 Node.js ≥ 22.11.0，这与锁文件中 `sass-loader@17.1.1` 的 `engines.node` 要求一致。当前 [CI](../.github/workflows/ci.yml) 使用 Node.js 20，安装时可能出现引擎版本警告。

```bash
# 从仓库根目录进入前端目录
cd frontend
npm ci --no-audit --no-fund
npm run serve -- --port 8081
```

访问 [http://localhost:8081/#/login](http://localhost:8081/#/login)。路由使用 hash 模式。浏览器请求 `/api/v1/dashboard/summary` 时，开发服务器将其原样代理到 `http://localhost:8080/api/v1/dashboard/summary`。

### 编译期配置

修改变量后重启开发服务器或重新构建。`VUE_APP_*` 会写入浏览器产物，不得包含 JWT 签名密钥、HMAC 密钥、数据库密码或模型凭证。

| 变量 | 默认值 | 使用场景 |
| --- | --- | --- |
| `VUE_APP_API_URL` | `/api/v1` | 同源部署保留默认值。分域部署填写包含 `/api/v1` 的后端地址，并在后端 `APP_CORS_ORIGINS` 中允许前端来源 |
| `VUE_APP_NAV_SCOPE` | `ledger` | 使用 `all` 扩展导航范围，支持风控岗视角 |
| `VUE_APP_SIM_ENABLED` | `true` | 设为 `false` 时隐藏演练台菜单并拦截 `/demo` 及其子路径 |
| `PUBLIC_PATH` | `/` | 指定静态资源根路径。部署到子目录时使用带前后斜杠的路径，例如 `/uqms/` |

## 导航与权限

找不到菜单或输入地址后发生跳转时，按以下顺序检查。

1. **登录状态**　[路由守卫](src/router/index.js)在未登录时跳转到 `/login`，登录后再判断目标路径。
2. **导航范围**　[navScope.js](src/utils/navScope.js) 默认拦截 `/risk`、`/postloan` 及其子路径。`/alerts` 预警中心仍可在账本模式下使用。范围外的路由会跳回工作台。
3. **岗位视角**　[roleView.js](src/utils/roleView.js) 控制菜单子集、默认页面和常用操作。切换视角不会授予后端权限。
4. **服务端授权**　系统管理要求 `ADMIN` 角色。贷后模块还受 `UQMS_LEGACY_MODULES_ENABLED` 控制，默认返回 HTTP 404。演示写入和代签代理分别由 `APP_DEMO_WRITE_ENABLED`、`APP_SIMULATOR_ENABLED` 控制，默认关闭。

| 视角 | 切换后默认页面 | 显示条件 |
| --- | --- | --- |
| 经办岗 | 业务前预检试算 `/preflight` | 默认可选 |
| 审批岗 | 运维复核 `/approval` | 默认可选 |
| 风控岗 | 风险监控 `/risk/monitor` | 扩展导航 `all` |
| 管理员 | 产品额度配置 `/quota/product-config` | 当前账号为管理员 |

例如，管理员登录后若仍在经办岗视角，侧栏只显示经办岗菜单。要查看演练台，先切换到管理员视角，再确认 `VUE_APP_SIM_ENABLED`。无需开启后端写入来检查菜单。

## 页面与组件

[App.vue](src/App.vue) 负责布局、岗位切换、主题和全局快捷键。[main.js](src/main.js) 初始化主题并挂载路由、状态管理、国际化与 Element Plus。

| 页面 | 源码入口 | 维护位置 |
| --- | --- | --- |
| 工作台 `/dashboard` | [Dashboard.vue](src/views/dashboard/Dashboard.vue) | [汇总 API](src/api/dashboard.js)、[指标口径提示](src/components/FilterBasisNote.vue)、[风险洞察](src/components/ai/InsightBar.vue) |
| 额度台账 `/quota` | [QuotaList.vue](src/views/quota/QuotaList.vue) | [额度表单](src/components/quota/QuotaFormDialog.vue)、[操作弹窗](src/components/quota/QuotaOperationDialog.vue)、[详情抽屉](src/components/quota/QuotaDetailDrawer.vue)、[表单与操作定义](src/views/quota/quotaMeta.js) |
| 多维查询 `/query` | [QuotaQueryView.vue](src/views/query/QuotaQueryView.vue) | [客户下钻](src/components/quota/CustomerDrilldownDrawer.vue)、[流水查询](src/components/quota/UsageQueryTab.vue)、[查询 API](src/api/view.js) |
| 业务前预检 `/preflight` | [PreflightCheck.vue](src/views/preflight/PreflightCheck.vue) | [业务输入](src/views/preflight/components/PreflightInputPanel.vue)、[试算结果](src/views/preflight/components/PreflightResultPanel.vue)、[AI 面板](src/views/preflight/components/PreflightAiPanel.vue)、[核对单导出](src/views/preflight/components/preflightUtils.js) |
| 演练台 `/demo` | [DemoCenter.vue](src/views/demo/DemoCenter.vue) | [演示数据下钻](src/views/demo/DemoDrilldownDrawer.vue)、[外部系统模拟](src/views/demo/ExternalSimulatorPanel.vue)、[演示标识](src/components/DemoOnlyBadge.vue) |

### 额度树与汇总

台账和多维查询共用 [QuotaHierarchyTree.vue](src/components/quota/QuotaHierarchyTree.vue)。`data` 接收节点数组，子节点放在 `children`。单笔查询将 `tree` 包成数组，客户查询直接传入根节点列表。

- `show-customer` 在节点名称中显示客户信息，`compact` 省略已用金额，`show-allocation` 控制分配模式标识。层级、分配方式与状态标签见 [QuotaTreeBadge.vue](src/components/quota/QuotaTreeBadge.vue)。
- [quota.js](src/api/quota.js) 通过 `GET /quotas/{quotaId}/hierarchy` 获取单笔管控链，通过 `GET /customers/{customerId}/quota-hierarchy` 获取客户额度树。
- 工作台和台账总额取后端汇总结果。禁止对树节点或分页列表二次加总。金额缺失或未经核验时应显示 `—` 或「数据缺失」。

**排查「过滤口径待后端同步」**　先查看 `GET /api/v1/dashboard/summary` 的 `data.filterBasis`。当前接口提供 `includedRowCount`、`excludedRowCount` 和 `excludedByReason`，提示组件读取 `includedCount`、`excludedCount` 等字段。字段未对齐时，页面可能显示待同步，核验请以接口响应为准。

### NEXUS 主题与智能协驾

| 入口 | 行为 |
| --- | --- |
| 顶栏「浅色账本 / AI 指挥舱」 | [theme.js](src/utils/theme.js) 设置根元素 `data-theme`，将选择保存在 `localStorage` 的 `uqms-theme`。首次访问默认为浅色 |
| [快速指令](src/components/CommandPalette.vue) | `Ctrl + K` 或 `⌘ + K` 打开，方向键选择，回车执行，`Esc` 关闭。支持页面检索与业务要素识别，[查看实机示例](../docs/screenshots/command-palette.jpg) |
| [协驾抽屉](src/components/AiCopilotDrawer.vue) | 两种主题都可打开。视口宽度达到 1440 px 时默认支持自动停靠，用户可手动切换悬浮或停靠。移动端使用遮罩抽屉 |
| [消息列表](src/components/ai/CopilotMessageList.vue) | 展示回复来源、核验步骤、预检结果与重试入口。通过 [aiContext.js](src/utils/aiContext.js) 共享最近一次预检和待回填金额 |

样式优先复用 [design-tokens.css](src/styles/design-tokens.css) 和 [theme.css](src/styles/theme.css)。外置 SCSS 文件需显式声明预处理器，例如 `<style lang="scss" scoped src="./App.scss"></style>`。两种主题的正文对比度均应达到 WCAG AA（至少 4.5∶1）。

## API 与错误处理

- 普通请求通过 [request.js](src/utils/request.js) 发送，默认超时 15 秒，自动附加 Bearer 令牌。`ApiResponse<T>` 的成功码兼容 `200` 和 `0`，直接返回的对象或数组由拦截器包装到 `data`。
- 收到 HTTP 401 或令牌失效业务码时，拦截器清理登录状态并跳转登录页。遇到 403 时先核对账号权限和请求来源。
- [ai.js](src/api/ai.js) 的 `POST /ai/chat/stream` 使用 `fetch` 读取 SSE，支持主动取消。流式客户端默认超时 30 秒，后端模型调用超时保持 15 秒。协驾只读，生成内容须经后端事实及数字校验。

## 验证清单

在 `frontend/` 下执行，构建产物写入 `dist/`。连续构建会覆盖上一份产物。

```bash
node tests/quotaCalc.test.mjs
npm run build
VUE_APP_NAV_SCOPE=ledger npm run build
VUE_APP_NAV_SCOPE=all npm run build
npm run lint -- --no-fix
```

| 场景 | 回归检查 |
| --- | --- |
| 主题与导航 | 切换主题并刷新，检查偏好保留。分别核对经办岗和审批岗的默认路由，确认 `ledger` 下访问 `/risk` 会跳回工作台 |
| 额度层级 | 使用同一额度 ID 比较台账和查询页的父子关系、总额与可用余额。检查紧凑模式和空数据状态 |
| 预检 | 按[样例](../README.md#一笔授信的两次预检)核对通过和阻断结果，确认试算前后台账余额一致 |
| 协驾 | 在宽屏和手机宽度下检查停靠、收起与重新打开。无模型凭证时核对规则模板和来源提示 |

贡献流程及安全要求见 [AGENTS.md](../AGENTS.md)，许可说明见[项目首页](../README.md#安全与许可证)。
