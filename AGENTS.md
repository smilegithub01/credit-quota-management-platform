# AGENTS.md

Guidelines for human and AI contributors working in `credit-quota-management-platform`.

## Stack & Canonical Entry Points

- **Backend**: Java 17, Spring Boot 3.2.0, MyBatis 3.0.3, MySQL 8, Redis + Redisson 3.24.3, Lombok, JUnit 5 + Mockito.
  - **Canonical API prefix**: `/api/v1` (`UnifiedCreditController`, `DataViewController`, `ProductQuotaConfigController`, `PreflightCheckController`, `PostLoanController`, `DashboardController`, `AuthController`, `SystemController`, `DemoController`).
  - **Legacy code**: `QuotaController` (`/api/quota`) and `QuotaServiceImpl` are legacy paths kept for compatibility—add new features under `/api/v1` instead.
  - **Database schema**: Base DDL is in `src/main/resources/db/schema.sql`; post-loan tables are currently created idempotently by `SchemaMigration.java` (`spring.sql.init.mode=never`).
- **Frontend**: Vue 3.2, **Vue CLI 5** (`frontend/vue.config.js`), Element Plus 2.3, Vuex 4, Vue Router 4 (hash history), Axios, ECharts 5.
  - Do **not** rely on `frontend/vite.config.js` (stale legacy config with mismatched proxy rewrite).
  - All API modules live in `frontend/src/api/*.js` and share `frontend/src/utils/request.js`.

## Build & Test Commands

```bash
# Backend unit tests (must pass before committing)
mvn test

# Backend package (CI runs tests)
mvn -B clean package

# Frontend install & build
cd frontend && npm ci --no-audit --no-fund && npm run build

# Frontend dev server
cd frontend && npm run serve
```

## Engineering Guardrails

1. **Concurrency & Locking**: Distributed locks in `UnifiedCreditServiceImpl` must use unified quota-dimension keys (`quota_lock_id_{quotaId}` / `quota_lock_{customerId}_{quotaType}`), never per-operation prefixes. Always acquire multiple ancestor locks in ascending `quotaId` order to prevent deadlocks.
2. **Transactions**: Inside `@Transactional` methods, do not swallow unexpected exceptions silently; call `markRollbackOnly()` (or throw `BusinessException`) so partial writes roll back cleanly.
3. **Dry-run / Read-Only Endpoints**: Pre-flight checks (`/api/v1/quotas/preflight-check`) and view endpoints (`/api/v1/views/*`) must stay strictly side-effect-free (no locks, no DB writes).
4. **Product Quota Rules**: Always read product rules dynamically from `ProductQuotaConfigService` rather than hardcoding product limits or statuses.
5. **UI Conventions**: Keep Element Plus `<el-select>` inside inline search forms explicitly sized (`width: 100%` or pixel width) so placeholders never clip. Follow clean light-mode enterprise styling (`#F5F7FA` canvas, white bordered cards).
6. **Git Hygiene**: Commit logically grouped changes with clear messages. Do not commit `target/`, `frontend/node_modules/`, or `frontend/dist/`.
