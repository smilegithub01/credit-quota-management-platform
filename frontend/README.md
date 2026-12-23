# 银行信贷额度管控平台前端

基于 Vue `3.2` + Element Plus `2.3` + **Vue CLI 5**（`vue-cli-service`）构建的银行信贷额度管控平台前端应用。

仓库整体架构、后端接口清单、环境变量与工程规范见根目录 [README.md](../README.md) 与 [AGENTS.md](../AGENTS.md)。

## 技术栈

- **框架与构建**：Vue `3.2`（`^3.2.13`）· Vue CLI `5`（`@vue/cli-service ~5.0.0`）
- **UI 与可视化**：Element Plus `2.3`（`^2.3.0`）· `@element-plus/icons-vue` · ECharts `5.4`
- **路由与状态**：Vue Router `4`（hash 路由）· Vuex `4`（`vuex-persistedstate`）
- **网络与国际化**：Axios `1.3` · vue-i18n `9`
- **样式**：Sass/SCSS + `src/styles/design-tokens.css` / `src/styles/theme.css`（浅色默认 + 深色「AI 指挥舱」）

## 目录结构

```text
frontend/
├── vue.config.js           # Vue CLI 5 构建与 /api 开发代理（指向 http://localhost:8080）
├── package.json            # 依赖与 npm 脚本
├── tests/
│   └── quotaCalc.test.mjs  # 额度口径纯函数单元测试
└── src/
    ├── api/                # 业务 API 模块（统一经 utils/request.js）
    ├── components/         # 公共组件（含 DemoOnlyBadge、AiCopilotDrawer、CommandPalette 等）
    ├── router/             # 路由配置
    ├── store/              # Vuex 状态管理
    ├── styles/             # design-tokens.css、theme.css、variables.scss、index.scss
    ├── utils/              # request.js、navScope.js、quotaCalc.js、theme.js 等
    ├── i18n/               # 国际化配置
    └── views/              # 业务视图（含已拆分的 preflight/ 目录）
```

## 快速开始

### 安装依赖

```bash
cd frontend
npm install
```

### 本地开发

```bash
npm run serve
```

开发服务器由 `vue-cli-service serve` 启动（默认端口 `8080`，若已被后端占用会自动切换至可用端口）。`vue.config.js` 会将 `/api` 原样代理至 `http://localhost:8080`，不重写路径。

### 测试与构建

```bash
# 额度口径纯函数单元测试
node tests/quotaCalc.test.mjs

# 默认构建（navScope.js 未设置 VUE_APP_NAV_SCOPE 时默认为 'ledger'）
npm run build

# 显式指定账本收敛模式构建
VUE_APP_NAV_SCOPE=ledger npm run build

# 全量菜单模式构建
VUE_APP_NAV_SCOPE=all npm run build

# ESLint 检查
npm run lint
```

构建产物输出至 `frontend/dist/`。

## 环境变量（编译期）

| 变量名 | 默认值 | 说明 |
| --- | --- | --- |
| `VUE_APP_API_URL` | `/api/v1` | Axios 实例 `baseURL`（定义于 `src/utils/request.js`），生产部署需指向后端 `/api/v1` 地址 |
| `VUE_APP_NAV_SCOPE` | `ledger` | 导航作用域（定义于 `src/utils/navScope.js`）：未设置时默认 `'ledger'`（隐藏 `/postloan` 与 `/risk`），设为 `'all'` 显示全量菜单 |
| `VUE_APP_SIM_ENABLED` | `true` | 设 `'false'` 时隐藏并拦截演练台 `/demo` |
| `PUBLIC_PATH` | `/` | 静态资源基础路径（定义于 `vue.config.js`），子路径部署时可覆盖 |

## API 响应约定

所有后端接口统一走 `/api/v1` 前缀与 `ApiResponse<T>` 结构（超时时间 `15000ms`）。前端不得对总额或可用余额做二次加总，缺失或未验证数据统一展示 `—` 或「数据缺失」。

## 许可证

与根仓库保持一致：本仓库暂未声明开源许可证，默认保留全部权利。详见根 [README.md](../README.md#安全与许可证)。
