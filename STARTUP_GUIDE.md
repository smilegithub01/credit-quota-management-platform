# 本地启动与验证

[项目首页](README.md) · [数据库迁移](docs/stage-a-flyway-baseline.md) · [前端开发](frontend/README.md) · [常见问题](#常见问题)

本文从一套独立的本地 MySQL 和 Redis 开始，验证登录、账本汇总、额度层级查询和业务前预检。全程保留鉴权，使用仓库自带的样例数据，无需配置模型密钥或开启演示写入。

| 准备项 | 本地约定 |
| --- | --- |
| 后端 | JDK 17、Maven，默认监听 `8080` |
| 前端 | Node.js ≥ 22.11.0、npm，开发服务器使用 `8081` |
| 存储 | MySQL 8.0（建议 ≥ 8.0.16，支持强制执行 `CHECK`）、Redis 7，默认端口分别为 `3306` 和 `6379` |
| 命令行 | Bash、MySQL 客户端、`redis-cli`、OpenSSL、curl。可选的接口验证使用 Python 3 标准库 |

以下命令均从仓库根目录开始。先用 `java -version`、`mvn -version`、`node -v` 核对实际版本，确认 `redis-cli ping` 返回 `PONG`。

## 1. 初始化本地数据库

**只在全新的本地环境执行本节。** `schema.sql` 指定库名 `credit_quota_db` 并写入样例数据。已有数据库请先备份，按[存量库迁移流程](docs/stage-a-flyway-baseline.md#存量库升级)核对缺失版本。严禁执行 `migration_to_optimized_schema.sql`。

当前基线在建表时已定义审计字段及 `business_system`，后续兼容旧库的七条 `ADD COLUMN` 会在空库导入时报 `ERROR 1060`。以下命令仅从输入流中过滤这七条重复语句，保留索引和其他变更。库名已存在时，`CREATE DATABASE` 会报错并停止。命令不会修改仓库中的 SQL 文件。

准备一个可建库、建表、创建和执行存储过程的本地迁移账号。按提示输入账号及密码，脚本在同一连接中依次导入基线和 V001–V011。

```bash
(
  set -eo pipefail
  db=src/main/resources/db
  read -rp '本地 MySQL 迁移账号: ' db_user
  {
    sed -E '
      s/^CREATE DATABASE IF NOT EXISTS credit_quota_db /CREATE DATABASE credit_quota_db /
      /^ALTER TABLE t_risk_warning ADD COLUMN (updated_by|updated_time) /d
      /^ALTER TABLE t_quota_usage_detail ADD COLUMN (created_by|created_time|updated_by|updated_time|business_system) /d
    ' "$db/schema.sql"
    for file in "$db"/migrations/V*.sql; do
      printf '\n'
      cat "$file"
      printf '\n'
    done
  } | mysql --host=127.0.0.1 --port=3306 --user="$db_user" --password --default-character-set=utf8mb4
)
```

核对导入输出后再启动应用。MySQL 遇到 SQL 错误会中止，脚本里的校验查询则需要人工检查。

| 版本 | 应看到的结果 |
| --- | --- |
| V003 | `cross_realm_cnt = 0`，`assertion_result = PASS` |
| V006 | `column_cnt = 15`，`assertion_result = PASS`，并列出 `chk_approval_action_maker_checker` |
| V010 | `polluted_story_rows = 0`，集团 `DEMO_GRP_HDCG` 及成员额度标为 `SIM` |
| V011 | `t_control_rule_policy` 的统计包含 `HARD_BLOCK`、`SOFT_WARN`、`WHITELIST` |

> **使用 Docker Compose 时**，当前 [docker-compose.yml](docker-compose.yml) 在首次创建 MySQL 数据卷时直接挂载原始 `schema.sql`，同样可能遇到重复列错误，且未挂载增量迁移。请先检查 MySQL 日志和已有表。保留已有数据卷，按实际完成的步骤处理。可单独使用 `docker compose up -d redis` 提供本地缓存。

## 2. 启动后端

在终端 A 设置应用连接信息。下例使用本地 MySQL 和 Redis，数据库账号需要对 `credit_quota_db` 有应用读写权限。若使用其他地址，设置 `SPRING_DATASOURCE_URL`、`SPRING_DATA_REDIS_HOST` 和 `SPRING_DATA_REDIS_PORT`。

```bash
read -rp '应用数据库账号: ' SPRING_DATASOURCE_USERNAME
read -rsp '应用数据库密码: ' SPRING_DATASOURCE_PASSWORD
echo
export SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD
export SPRING_DATASOURCE_URL='jdbc:mysql://127.0.0.1:3306/credit_quota_db?sslMode=PREFERRED&serverTimezone=UTC&characterEncoding=utf8'
export APP_AUTH_SECRET="$(openssl rand -hex 32)"

# 仅首次创建 admin 时需要
read -rsp '设置本地 admin 初始密码: ' UQMS_ADMIN_INIT_PASSWORD
echo
export UQMS_ADMIN_INIT_PASSWORD

mvn spring-boot:run
```

[DataInitializer](src/main/java/com/bank/creditquota/config/DataInitializer.java) 仅在 `admin` 不存在且初始密码非空时创建账号并分配 `ADMIN` 角色。已有账号的密码保持不变。首次登录成功后，后续启动可省略初始密码。示例每次生成新签名密钥，原有登录令牌会失效。

保持 `spring.sql.init.mode=never` 和 `spring.flyway.enabled=false`。启动日志中若出现「系统用户/角色初始化跳过」，请先核对系统表和应用账号权限。

## 3. 打开工作台

在终端 B 检查后端，再启动 Vue CLI 开发服务器。

```bash
curl -fsS http://localhost:8080/actuator/health
curl -i http://localhost:8080/api/v1/auth/me
```

健康检查应返回 `status=UP`。未携带令牌时，第二个请求应返回 HTTP `401`，表明鉴权已生效。

```bash
cd frontend
npm ci --no-audit --no-fund
npm run serve -- --port 8081
```

打开 [本地工作台](http://localhost:8081/#/login)，使用 `admin` 和刚设置的密码登录。开发代理将 `/api` 原样转发到 `http://localhost:8080`。请使用 `localhost` 访问前端，默认跨域白名单中包含 `http://localhost:8081`。

## 4. 验证一笔业务

首次登录使用「经办岗」视角。下列编号来自本地种子数据，存量环境需替换成实际可查询的编号。

| 页面 | 操作 | 验证点 |
| --- | --- | --- |
| [工作台](http://localhost:8081/#/dashboard) | 查看授信总额、已用额度和可用额度 | 通过下方接口示例核对汇总范围，避免把分页小计当成全行总额 |
| [多维查询视图](http://localhost:8081/#/query) | 输入 `DEMO_GRP_HDCG`，点击「查客户额度树」 | 展开集团、成员客户和产品节点，核对父子关系 |
| [业务前预检试算](http://localhost:8081/#/preflight) | 选择恒远科技股份有限公司（`CUST0002`），指定额度 ID `2`，选择「额度占用」，期限 12 个月。先试算 `1000000` 元，再改为 `80000000` 元重算 | 对照[两次预检结果](README.md#一笔授信的两次预检)，核对判定、阻断层级及快照编号。样例额度有到期日，判定随业务日期和余额变化 |

预检不会扣减或冻结额度。服务会尝试保存核对单快照，导出成功后才能确认该快照可查。`PASS` 仅代表当次试算通过。

### 可选的接口联调

在终端 C 运行以下示例。脚本从终端读取本地管理员密码，登录后读取汇总、试算 100 万元并核对导出的快照编号。

```bash
python3 - <<'PY'
import getpass
import json
from urllib.request import Request, urlopen

base = "http://localhost:8080/api/v1"
headers = {"Content-Type": "application/json"}

def request(path, body=None):
    payload = json.dumps(body).encode() if body is not None else None
    with urlopen(Request(base + path, data=payload, headers=headers), timeout=15) as response:
        return json.load(response)

def api(path, body=None):
    result = request(path, body)
    if result["code"] != 200:
        raise SystemExit(result["message"])
    return result["data"]

login = api("/auth/login", {"username": "admin", "password": getpass.getpass("admin 密码: ")})
headers["Authorization"] = "Bearer " + login["token"]
print("当前用户", api("/auth/me")["username"])
basis = api("/dashboard/summary")["filterBasis"]
print("汇总范围", basis)
check = api("/quotas/preflight-check", {
    "customerId": "CUST0002", "quotaId": 2, "actionType": "OCCUPY",
    "amount": 1000000, "termMonths": 12
})
print("预检判定", check["decision"], check["summary"])
if check["sideEffect"] is not False:
    raise SystemExit("预检返回的 sideEffect 异常")
number = check["snapshotNo"]
snapshot = request(f"/preflight/{number}/export?format=json")
if snapshot["snapshotNo"] != number:
    raise SystemExit("快照编号与预检结果不一致")
print("核对单导出成功", number)
PY
```

## 常见问题

| 现象 | 优先检查 |
| --- | --- |
| 建库报 `1007` 或导入中途失败 | 确认目标库与已建表。MySQL DDL 可能已提交，保留错误和备份，避免直接重放整份基线或用 `--force` 跳过错误 |
| 健康检查失败 | 分别核对 JDBC 地址、数据库授权、Redis 地址和端口，查看后端启动日志中第一条连接异常 |
| 健康检查正常但无法登录 | 检查 `t_sys_user`、`t_sys_role`、`t_sys_user_role`，确认管理员已初始化。修改初始密码变量不会重置已有账号 |
| 登录请求出现 `403` 或 `Invalid CORS request` | 确认浏览器来源为 `http://localhost:8081`。自定义来源需加入后端 `APP_CORS_ORIGINS`，重启后端生效 |
| 页面请求失败或返回前端 HTML | 检查 `VUE_APP_API_URL` 和 [开发代理](frontend/vue.config.js)。后端改用其他端口时需同步调整 API 地址 |
| 访问某个菜单后跳回工作台 | 核对[导航范围、岗位视角和权限](frontend/README.md#导航与权限)。贷后接口还受后端独立开关限制 |
| 快照导出返回 `404` | 核对 `snapshotNo`、`t_precheck_snapshot` 和后端 `Failed to persist precheck snapshot` 日志 |

更多验证命令见[构建与测试](README.md#本地启动与测试)。配置项以 [application.properties](src/main/resources/application.properties) 为准。
