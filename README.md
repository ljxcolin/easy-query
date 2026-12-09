# EasyQuery

**带透明分片能力的 Web SQL 客户端** —— 把分库分表后的查询，做成「写一条普通 SQL」这么简单。

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2-brightgreen)
![Vue](https://img.shields.io/badge/Vue-3.4-42b883)
![License](https://img.shields.io/badge/License-Apache%202.0-blue)

---

## 它是什么

数据源和分片规则配好之后，在网页上写 `SELECT * FROM t_order WHERE id BETWEEN 1200 AND 2800`，
平台自动把它改写成对 `t_order_1` / `t_order_2` 的 `UNION ALL`，执行、合并、排序、分页一次完成。
**业务代码不用改、不用换驱动、不用加依赖**，也不需要把应用改造成分片中间件。

## 它不是什么

- **不是分片中间件**（不是 ShardingSphere 的替代品）。它不接管应用的数据访问链路，
  只是一个「能看懂分片规则、帮你把 SQL 跑对」的查询工具。
- **不是数据库代理**。它不做协议级代理，SQL 经 REST 进来、由服务端改写后直连 MySQL 执行。
- **改写不了就原样执行**，绝不静默返回算错的结果。这一点见[改写失败怎么办](#改写失败怎么办)。
- 写入侧的分布式事务不在范围内（见[已知限制](#已知限制)）。

---

## 界面

| 工作台 | SQL 查询 |
|---|---|
| ![工作台](docs/images/01-console.png) | ![SQL 查询](docs/images/04-sql-query.png) |

| 数据源 | 分片规则 |
|---|---|
| ![数据源](docs/images/02-data-sources.png) | ![分片规则](docs/images/03-sharding-rules.png) |

| 数据源详情（连接 + 规则） | 登录 |
|---|---|
| ![数据源详情](docs/images/05-data-source-detail.png) | ![登录](docs/images/06-login.png) |

> 截图取自本仓库的演示环境（`docker compose up` 之后的状态），数据为样例数据。

---

## 三步跑起来

前置：安装 Docker（含 compose 插件）。**不需要本机装 JDK / Maven / Node**。

```bash
# 1. 准备环境变量（至少改掉三个密码类配置）
cp .env.example .env

# 2. 起 MySQL + 后端 + 前端
docker compose up -d --build

# 3. 打开 http://localhost:8088
```

首次启动会自动完成：建元数据库 `easyquery`、建演示库 `demo`、创建 4 张物理分片表
`t_order_0..3` 并灌入 4000 行样例数据、写入一条 RANGE 分片规则和一个演示账号。

登录：手机号 `13800138000`，验证码点「获取验证码」后自动填充
（演示环境是模拟通道，不会真发短信）。

启动后可以立刻验证分片是否生效：

```sql
-- 命中 t_order_1 + t_order_2
SELECT * FROM t_order WHERE id BETWEEN 1200 AND 2800 ORDER BY id DESC LIMIT 10;

-- 只命中 t_order_1
SELECT * FROM t_order WHERE id = 1500;
```

映射关系：`id` 0-999 → `t_order_0`，1000-1999 → `t_order_1`，2000-2999 → `t_order_2`，
3000-3999 → `t_order_3`。

| 服务 | 端口 | 说明 |
|---|---|---|
| 前端 | `8088` | nginx 托管静态站并反代 `/api` |
| 后端 | `127.0.0.1:18080` | 只监听回环地址，避开本机常被占用的 8080 |
| MySQL | `127.0.0.1:3307` | 同样只监听回环地址 |

停止并清理：`docker compose down`（想连数据卷一起清掉就加 `-v`）。

---

## 核心概念

| 概念 | 说明 |
|---|---|
| **逻辑表 / 物理表** | 逻辑表 `t_order` → 物理表 `t_order_0..3`。分片是「同库多表」，一个数据源一个连接池，跨库分片不在当前范围内 |
| **分片规则** | 逻辑表名 + 分片列 + 策略。同一数据源内按逻辑表名精确匹配，一个数据源可挂多条规则 |
| **规则热更新** | 规则存在 `sharding_rule` 表，运行时增删改**即时生效，无需重启**（`DataSourceLoader` 同步内存态） |
| **分片策略** | `HASH` / `RANGE` / `YEAR` / `YEAR_MONTH` / `MONTH` / `DAY`，共 6 种 |
| **分片键来源** | 从 SQL 的 `WHERE` 条件里解析，不是请求参数 |

## 一次查询发生了什么

```
POST /api/sql/query  { dataSourceId, sql }
 └─ SqlExecutorService
     ├─ 取运行时的 DataSourceEntry（数据源 + 规则 + 连接池）
     ├─ JSqlParser 解析成 AST
     ├─ SelectSqlRewriter.rewriteWithOutcome(...)
     │   ├─ 按 FROM 表名找分片规则，递归解析 WHERE → 分片条件
     │   ├─ 策略算出命中后缀（如 ["1","2"]）
     │   ├─ 每个后缀 clone 一份 AST、替换表名（JOIN 绑定表同步替换右表）
     │   ├─ 多分片 → 派生表包裹 UNION ALL，全局语义提到外层
     │   └─ 改不了 → 返回原始 SQL（FALLBACK）
     └─ 执行 → ResultSet → List<Map<String,Object>>
```

改写结果长这样（以下均为测试里逐字断言的期望值）：

```sql
-- 输入
SELECT * FROM t_order WHERE id BETWEEN 1200 AND 2800;
-- 输出：分支不带 ORDER BY / LIMIT，避免「每片各取 N 条再拼」
SELECT * FROM ((SELECT * FROM t_order_1 WHERE id BETWEEN 1200 AND 2800)
 UNION ALL (SELECT * FROM t_order_2 WHERE id BETWEEN 1200 AND 2800)) t_order;

-- 聚合：各分片只取原始行，聚合在外层整体重算
SELECT status, COUNT(*) c, SUM(amount) s
  FROM ((SELECT * FROM t_order_0) UNION ALL (SELECT * FROM t_order_1)
   UNION ALL (SELECT * FROM t_order_2) UNION ALL (SELECT * FROM t_order_3)) t_order
 GROUP BY status HAVING COUNT(*) > 1 ORDER BY c DESC LIMIT 3;

-- 单分片：只换表名，ORDER BY / LIMIT / 窗口函数 / FOR UPDATE 语义不变
SELECT * FROM t_order_0 WHERE id = 100 ORDER BY id DESC LIMIT 10;
```

派生表别名刻意沿用原表名（或原别名），这样 `ORDER BY t.id`、`WHERE o.id = ...`
这类限定列名在外层仍然可解析。

---

## 支持矩阵

**支持**：`PlainSelect`、`UNION` 等集合运算；`WHERE` 中的 `AND`、括号、
`=`、`IN`（值列表）、`BETWEEN`、`!=`、`>`、`>=`、`<`、`<=`、`LIKE`、`IS [NOT] NULL`；
单分片与多分片路由；`ORDER BY` / `LIMIT` / `OFFSET`；`COUNT` / `SUM` / `AVG` / `MIN` / `MAX`、
`GROUP BY` / `HAVING`、`DISTINCT`；绑定表 `JOIN`。

**不支持**——下面这些是「改写后无法保证结果正确」或「只能全分片」的写法，以及平台的反应：

| 写法 | 原因 | 平台行为 |
|---|---|---|
| `FROM` 是子查询 / 派生表 | 无法确定分片规则 | 回落原始 SQL |
| `JOIN` 右表也是分片表但分片列不同 | 关联结果无法保证 | 回落原始 SQL |
| 跨分片窗口函数 `OVER (...)` | 计算范围跨片，结果必错 | 回落原始 SQL |
| 跨分片 `SELECT ... FOR UPDATE` | 锁语义跨片无法保证 | 回落原始 SQL |
| 聚合 + 分片表 `JOIN` 且跨多片 | 无法在 UNION 结果上正确重算 | 回落原始 SQL |
| `WHERE` 中用 `OR` 命中分片列 | 只能全分片扫描（结果仍正确） | 全扫，可配成回落或拒绝 |
| 分片列上的子查询 `IN (SELECT ...)` | 同上 | 同上 |
| 分片列被函数包裹，如 `DATE(created_time) = ...` | 解析不出确定范围 | 全分片扫描 |

> 「结果可能错」的一律不硬撑；「只是变慢」的告警后全分片扫描。单分片不受上述任何限制。

### 改写失败怎么办

`UnsupportedSqlPolicy` 三档，默认 `PASS_THROUGH`：

| 策略 | 行为 |
|---|---|
| `PASS_THROUGH`（默认） | 执行用户**原文**，日志 WARN 说明原因；若因逻辑表不存在而执行失败，错误信息会带上回落原因 |
| `SCAN_ALL_SHARDS` | 只在「全分片结果仍正确」的场景生效，告警后全扫，变慢但结果正确 |
| `FAIL_FAST` | 严格模式：抛异常，不执行 |

---

## 模块结构

```
easy-query/
├── easy-query-core/     # 框架无关的核心：分片策略、AST 改写、结果处理、连接池适配
├── easy-query-web/      # Spring Boot 服务：REST API、JPA、DataSourceLoader（启动装配 + 热更新）
├── easy-query-ui/       # Vue 3 管理台：数据源 / 分片规则 / SQL 查询（Monaco 编辑器）
├── easy-query-example/  # 命令行示例
├── docker/              # 后端多阶段镜像、前端 nginx 镜像、MySQL 初始化脚本
└── docs/                # 配置说明、部署 nginx 示例、SQL 脚本、界面截图
```

技术栈：Java 21 / Spring Boot 3.2 / JSqlParser 4.6 / HikariCP / JPA /
Vue 3.4 / Vite 5 / Element Plus / Monaco。

## 本机开发

需要 JDK 21、Maven 3.6+、Node 18+（仓库里没有 `mvnw`，需自行安装 Maven）。

```bash
mvn clean install -DskipTests            # 全量构建
mvn -pl easy-query-core -am test         # 只跑核心模块测试
mvn -pl easy-query-web spring-boot:run   # 后端 :8080

cd easy-query-ui
npm install
npm run dev          # 前端 :3000，/api 经 vite 代理到 :8080
npm run type-check
```

数据库初始化：`docs/sql/easy-query.sql` 建元数据库；或直接 `docker compose up -d mysql`
得到带样例数据的环境。

## 配置

所有凭证走环境变量注入。`application.yml` / `-dev` / `-test` / `-prod` 四份 profile 彼此独立，
共用同一组变量名：

| 变量 | 说明 |
|---|---|
| `ESQ_DB_HOST` / `ESQ_DB_PORT` | 元数据库地址 |
| `ESQ_DB_USERNAME` / `ESQ_DB_PASSWORD` | 元数据库账号 |
| `ESQ_JWT_SECRET` | HS256 签名密钥，**≥32 字符**；未注入时启动直接失败并提示 |

详见 [docs/CONFIGURATION.md](docs/CONFIGURATION.md)。

## 已知限制

- **参数绑定未打通**：`WHERE id = ?` 在改写阶段拿不到值，无法精确路由，会退化为全分片；
  当前接口也只接受字面量 SQL。这是下一步的重点。
- **结果集没有上限**：`SELECT *` 打到超大表会把内存撑爆，`maxRows` / 超时还没做。
- **无 CI**：测试靠本地跑，还没有 `mvn verify` + 自动检查。
- **写入侧分布式事务、监控**是骨架，未接入执行链路。
- 开发 / 测试 profile 里保留了本地默认值以便开箱启动，**生产环境必须全部用环境变量覆盖**。

## 贡献

欢迎 Issue 和 PR。改代码前请读 [AGENTS.md](AGENTS.md)——里面写了模块边界、分片实现的硬性约束
（策略必须无状态、表名只走 `TableUtils`、只允许走 AST 改写等）和改完的自查清单。

提交前请确保 `mvn -pl easy-query-core -am test` 通过，`SelectSqlRewriterTest` 里的
golden SQL 断言随改动同步更新。

## License

[Apache License 2.0](LICENSE)
