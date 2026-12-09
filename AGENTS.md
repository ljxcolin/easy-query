# AGENTS.md

> 面向在本仓库里写代码的 AI 助手（人类贡献者同样适用）。
> 目标：最短篇幅说清三件事 —— **这是什么、东西在哪、改代码必须守哪些规矩**。
> 与代码冲突时以代码为准，并顺手把本文件改对。

---

## 1. 项目定位

easy-query 是一个 **Java 21 + Spring Boot 3 的分片查询工具**，不是分片中间件、也不是纯 jar 工具库：

- **定位：透明分片查询**。SQL 能被安全改写就走物理分片，改不了就回落到原始 SQL 交给数据库，
  让用户"不用改代码、不用换驱动也能跨片查"，而不是像中间件那样介入并接管全部读写；
- 数据源与分片规则以**数据库表**（`data_source` / `sharding_rule`）为唯一事实来源；
- 启动时由 `DataSourceLoader` 装配成内存态，运行期增删改**即时生效，无需重启**；
- 对外是 REST API + Vue 管理台，本质是一个「带透明分片能力的 Web SQL 客户端」。

**已实现**：HASH / RANGE / YEAR / YEAR_MONTH / MONTH / DAY 六种分片策略 + SELECT 改写（多分片拼 `UNION ALL`）。
**仍是骨架**：分布式事务、监控，见 §9。

---

## 2. 技术栈（以 pom / package.json 为准，勿凭记忆写版本）

| 层 | 组件 | 版本 |
|---|---|---|
| 语言 | Java | 21（父 pom 固定，勿降级） |
| 构建 | Maven | 3.6+，**仓库无 mvnw** |
| 核心库 | JSqlParser | 4.6（`net.sf.jsqlparser.*`） |
| 连接池 | HikariCP | 5.0.1 |
| 日志 | Log4j2 + slf4j | 2.22.0 / Boot 3.2.0 |
| 后端 | Spring Boot（web / data-jpa / actuator） | 3.2.0 |
| 驱动 | mysql-connector-j | 8.0.33 |
| 测试 | JUnit 5 / Mockito | 5.9.1 / 5.3.1 |
| 前端 | Vue / Vite / TS | 3.4 / 5.2 / 5.9 |
| 前端 UI | Element Plus / Monaco | 2.6 / 0.46 |

---

## 3. 仓库结构

```
easy-query/
├── pom.xml                          # 父 POM：JDK 21、依赖版本、模块聚合
├── AGENTS.md                        # 本文件
├── docker-compose.yml               # 一键启动：mysql + backend + ui
├── docker/                          # Dockerfile.backend / Dockerfile.ui / nginx.conf / mysql/init/
├── docs/
│   ├── CONFIGURATION.md             # 环境变量表与注入方式（凭证一律外部注入）
│   ├── EASYQUERY_USAGE.md           # 使用说明（API 已过时，见 §9）
│   ├── easy_query_sharding_plan.md  # 早期实现计划
│   ├── images/                      # README 界面截图
│   └── sql/                         # easy-query.sql=元数据库；db0/db1.sql=分片库样例
├── easy-query-core/                 # 核心库，框架无关
│   └── src/main/java/com/easyquery/core/
│       ├── sharding/                # ShardingStrategy 接口 + HASH/RANGE/YEAR + Factory + SqlCondition
│       ├── parser/                  # JSqlParser 封装，SqlParseResult
│       ├── rewriter/                # SqlRewriter + SelectSqlRewriter（★ 改写核心）
│       ├── adapter/                 # DatabaseAdapter + MySQL/PostgreSQL 实现（HikariCP）
│       ├── result/                  # ResultHandler：ResultSet→List<Map>，含合并/排序/分页/聚合
│       ├── model/                   # DataSourceEntry（★ 运行时单元）、*Config
│       ├── enums/                   # StrategyType / ConditionType / SqlType / DatabaseType
│       ├── utils/                   # TableUtils（表名拼拆，唯一入口）、UrlUtils
│       └── config|monitor|transaction/   # 骨架实现，暂无调用方
├── easy-query-web/                  # Spring Boot 服务
│   └── src/main/java/com/easyquery/web/
│       ├── loader/DataSourceLoader.java   # ★ 启动装配 + 运行时热更新
│       ├── config/EasyQueryConfig.java    # 核心组件 Bean 声明
│       ├── controller/              # DataSource / ShardingRule / Sql / SqlQuery
│       ├── service/{iface,impl}/    # SqlExecutorService ★ 执行链路
│       ├── entity/ repository/      # JPA（data_source / sharding_rule / sql_query）
│       └── model/                   # Response<T>、SqlRequest
├── easy-query-example/              # 命令行示例
└── easy-query-ui/                   # Vue 3 管理台
    └── src/
        ├── views/                   # Home / DataSource / DataSourceDetail / ShardingRule / SqlQuery
        ├── api/                     # request.ts（唯一 axios 实例）+ 各资源封装
        ├── router/index.ts          # history 路由（需服务端 SPA 回退）
        └── types/index.ts           # 与后端 DTO 对齐的 TS 类型
```

---

## 4. 核心概念（动手前必须看懂）

| 概念 | 说明 |
|---|---|
| **逻辑表 / 物理表** | 逻辑表 `t_order` → 物理表 `t_order_0..N`。拼/拆只走 `TableUtils` |
| **DataSourceEntry** | 运行时唯一单元：`Map<Long, DataSourceEntry>`，key 是**数据源 ID**。内含 `DataSourceConfig`、`DatabaseAdapter`、`List<ShardingRuleConfig>`（已填充 `availableTableNames`）、`tables` |
| **规则匹配** | 同一数据源内按**逻辑表名精确匹配**，大小写敏感；一个数据源可挂多条规则 |
| **分片结果** | 策略返回的是**后缀列表**（如 `["1","2"]`），不是完整表名 |
| **后缀数值** | 时间/范围类策略把分片键统一换算成「后缀数值」再与可用表比对：RANGE = `floor((v-rangeStart)/rangeStep)+shardingStart`，YEAR = `yyyy`，MONTH = `M`，DAY = `d`，YEAR_MONTH = `yyyyMM` |
| **策略实例** | `ShardingStrategyFactory` 用静态 `Map.of` 持有**单例**，所有数据源共用 → 策略必须无状态 |
| **绑定表** | JOIN 右表也有规则且 `shardingColumn` 与主表相同 → 沿用主表后缀；否则右表不改写 |
| **StrategyConfig** | HASH→`shardingCount`/`shardingStart`；RANGE→`rangeStart`/`rangeStep`；时间类→`padZero`（仅 UI 展示，路由以后缀实际宽度为准） |

---

## 5. 一次查询的时序

```
POST /api/sql/query  {dataSourceId, sql}
 └─ SqlController → SqlExecutorService
     ├─ DataSourceLoader.getDataSourceEntry(id)          // 无则抛 SQLException
     ├─ SqlParser.parse(sql)                             // JSqlParser → SqlParseResult
     ├─ SelectSqlRewriter.rewrite(entry, parseResult)
     │   ├─ 在 entry 里按 FROM 表名找 ShardingRuleConfig
     │   ├─ 递归解析 WHERE（AND/Parenthesis）→ List<SqlCondition>
     │   ├─ strategy.doSharding(rule, conditions) → 后缀列表
     │   ├─ 每个后缀 clone 一份 SQL、替换表名、按需改 JOIN 右表
     │   └─ 多分片 → buildUnionSql(UNION ALL)
     └─ adapter.getConnection() → PreparedStatement → ResultHandler.handleResultSet
```

⚠️ 分片键来自 **SQL 的 WHERE 条件**，不是请求参数。找不到分片条件时退化为「全部分片」。

⚠️ **本项目是「带透明分片能力的查询工具」，不是分片中间件**：改写只是加速手段，不是执行前提。
改写阶段发现无法保证正确性的写法，默认**回落执行用户提交的原始 SQL**（`RewriteOutcome.Status.FALLBACK`
带上原因与建议，落 WARN 日志），而不是拒绝执行。只有在显式配置 `UnsupportedSqlPolicy.FAIL_FAST`
时才会抛 `UnsupportedSqlException`。因此 `SqlParseResult.originalSql` 必须保存用户提交的原串，
不能用 `statement.toString()`——重新序列化会改变空格/注释/占位符形式，回落就不是"原文"了。

---

## 6. 构建与运行

**最省事的一条路（推荐给首次接触的人）**：`cp .env.example .env && docker compose up -d --build`，
三个容器（mysql / backend / ui）自带元数据表、4 张分片表和 4000 行样例数据，
前端在 http://localhost:8088，后端映射到 `127.0.0.1:18080`，MySQL 映射到 `127.0.0.1:3307`
（刻意避开 8080/3306，防止和本机开发环境打架）。镜像定义在 `docker/Dockerfile.backend`
与 `docker/Dockerfile.ui`，初始化脚本在 `docker/mysql/init/`（按文件名顺序执行，只在数据目录为空时生效）。

```bash
# 前置：JDK 21、Maven 3.6+（无 wrapper，需自行安装）、Node 18+
mvn clean install -DskipTests            # 全量构建
mvn -pl easy-query-core -am test         # 只测核心模块
mvn -pl easy-query-web spring-boot:run   # 后端 :8080

cd easy-query-ui
npm install
npm run dev          # 前端 :3000，/api 经 vite 代理重写后转发到 :8080
npm run type-check   # vue-tsc，改 TS 后必跑
```

数据库：先执行 `docs/sql/easy-query.sql` 建元数据库；分片库需自行创建 `user_0..user_N` 等物理表（`db0.sql`/`db1.sql` 只是单表空壳）。

> ⚠️ 改 JPA 实体时必须同步 `docker/mysql/init/02-metadata.sh` 的建表语句与 seed ——
> 那是 compose 首次启动时唯一会跑的 SQL，字段对不上会导致容器起来的后端读不到数据。

> 本机事实：Java 21.0.9 ✓、Node 22 ✓、Maven **未安装**、`node_modules`/`target` 均不存在 → 首次构建会下载全部依赖。
> `docs/images/*.png` 是 README 用的界面截图，由真实前端 + 拦截 `/api` 的 mock 渲染而来，不是手绘。


---

## 7. 编码约束（硬性）

### 7.1 模块边界

1. **core 不依赖 Spring 容器**：不写 `@Component`/`@Autowired`，日志只用 slf4j API。需要容器能力时在 web 层包一层。
2. core 新增可注入组件遵循 `接口 + impl/ 实现 + XxxFactory`，并在 `EasyQueryConfig` 注册 Bean。
   例外：`DatabaseAdapter`、`ShardingStrategy` 由工厂按配置动态创建，**不进容器**。
3. web 层只做编排与 IO，**分片算法、SQL 改写一律留在 core**。

### 7.2 分片实现

4. 新增策略三件套齐活：`StrategyType` 加枚举 → 实现类 → `ShardingStrategyFactory` 静态 Map 注册。缺一不可。
5. **`setAvailableTables` 必须实现且不得抛异常**。`DataSourceEntry.refresh()` 会对每条规则调用它，早期 RANGE/YEAR 空实现抛 `UnsupportedOperationException`，直接把整个数据源拖垮过；现在 refresh 已做单规则隔离，但规则本身仍不许抛。
6. 策略实现必须**无状态**（实例全局共享）；可变数据只能挂在 `ShardingRuleConfig` 上。
7. 物理表名一律走 `TableUtils.getPhysicalTableName/getSuffix/getPrefix`，**禁止手写 `table + "_" + n`**。
8. 定位不到分片时返回**全部可用分片**，不要返回 `null`、不要抛异常。

### 7.3 SQL 处理

9. 只通过 JSqlParser 的 **AST** 改写，禁止对 SQL 字符串做 `replace`/拼接。
10. 当前支持：`PlainSelect`、`SetOperationList`；WHERE 中 `AND`/括号/`=`/`IN`/`BETWEEN`/`!=`/`>`/`>=`/`<`/`<=`/`LIKE`/`IS [NOT] NULL`。
11. **多分片改写规则（语义正确性底线，改动前务必先读测试）**：
    - 无聚合：各分支去掉 `ORDER BY`/`LIMIT`/`OFFSET`/`DISTINCT`，用派生表包裹 `UNION ALL`，
      再在最外层统一施加——否则会生成 `... LIMIT 10 UNION ALL ... LIMIT 10` 这种既非法又错结果的分页；
    - 有聚合（`COUNT`/`SUM`/`AVG`/`MIN`/`MAX` 或 `GROUP BY`/`HAVING`）：分支只做 `SELECT *` 取原始行，
      由外层整体重算，绝不能"每片各算一遍再拼"；
    - 派生表别名沿用原表名/别名（`FROM (...) t_order`），这样 `ORDER BY t.id` 在外层仍可解析。
12. **无法保证正确性的写法默认回落原始 SQL**，绝不静默返回算错的结果，也不无故拒绝查询：
    - 结果必错（即使全分片扫也错）→ 回落：`FROM` 为子查询、JOIN 右表分片列与主表不一致、
      跨分片窗口函数、跨分片 `FOR UPDATE`、聚合 + 分片表 JOIN；
    - 只能全分片、结果仍正确（`OR` 命中分片列、分片列上的子查询 `IN`）→ 由 `UnsupportedSqlPolicy`
      决定：`PASS_THROUGH`（**默认**，回落原文）/ `SCAN_ALL_SHARDS`（告警后全分片改写）/ `FAIL_FAST`（抛异常）；
    - 回落时 `RewriteOutcome` 必须带上 `reason` 与 `hint`，供界面提示"这条为什么没走分片"。
13. 改写必须保留 `?` 占位符语义，别把占位符替换成字面量。
14. RANGE/YEAR 的比较类条件会**多扫边界分片**（如 `id > 1999` 仍带上 1999 所在分片）。这是有意取舍：改写后的 SQL 保留了原谓词，多扫不会多出数据，少扫才会漏数据。
15. JSqlParser 4.6 的两个坑：`Column.getName(false)` 会带限定名（`o.id`），取纯列名要用 `getColumnName()`；
    `InExpression` 的子查询走 `getRightExpression()`，`getRightItemsList()` 此时为 `null`。

### 7.4 API

13. 统一返回 `Response<T>{code,message,data}`，HTTP 状态恒为 200，业务码放 body；controller 继承 `BaseController`。参考 `SqlController` 的 try/catch 范式，别把异常堆栈直接抛给前端。
14. 路径用资源复数：`/data-sources`、`/sharding-rules`、`/sql`、`/sql-queries`。
15. 数据源/规则的写操作必须**先落库、再刷新 `DataSourceLoader` 内存态**，两端不能只改一边。
16. 更新分片规则时，必须**先记下旧的 `dataSourceId + tableName`** 再去 `BeanUtils.copyProperties`，否则旧规则会残留在运行时。

### 7.5 前端

17. HTTP 只走 `src/api/request.ts` 的 axios 实例（baseURL 取 `VITE_API_BASE_URL`），**禁止组件内直接 import axios**。
18. 类型集中在 `src/types/index.ts`，后端 DTO 变了同步改这里。
19. 组件用 `<script setup lang="ts">` + Composition API；UI 用 Element Plus，SQL 编辑用 Monaco。
20. 路由按环境分流：`history: import.meta.env.DEV ? createWebHashHistory() : createWebHistory()`。
    开发用 hash（免配置），生产用 history（URL 不带 `/#/`，部署需 `try_files` 回退，见 `docs/deploy/nginx.conf`）。
    ⚠️ 凡是要「记录当前地址并跳登录页」的逻辑，一律走 `src/utils/routerMode.ts` 的
    `currentPath()` / `buildLoginUrl()`，不要自己拼 `location.hash` 或 `pathname`。

### 7.6 通用

21. 注释 / Javadoc 用中文，保持现有风格；对外公共方法写 `@param`/`@return`。
22. 日志用 `LoggerFactory.getLogger(X.class)`，禁止 `System.out`。
23. 依赖版本统一放父 pom `<properties>`，子模块只引用不写 `<version>`（现存历史遗留除外）。
24. 改 JPA 实体**必须同步** `docs/sql/easy-query.sql`（当前已漂移，见 §9）。
25. 不提交 `.idea/`、`target/`、`node_modules/`、`dist/`。
26. 文件编码 UTF-8，换行沿用仓库现状（CRLF）。

---

## 8. 改完自查清单

- [ ] 新增策略 → 枚举、实现、工厂注册、`setAvailableTables` 四处都动了？
- [ ] 改实体 → `docs/sql/easy-query.sql` 对得上？`@Column(name=...)` 拼写与脚本一致？
- [ ] 改接口/DTO → `src/types/index.ts` 与前端 `api/*.ts` 同步？
- [ ] 改 `EasyQueryConfig` → 新 Bean 能被 `SqlExecutorService` 注入到？
- [ ] 动过分片/改写 → 跑 `easy-query-core` 的 `ShardingStrategyTest` 与 `SelectSqlRewriterTest`，并覆盖单分片、多分片（`IN`/`BETWEEN`）、无分片键三种情况？
- [ ] 前端改动 → `npm run type-check` 通过？

---

## 9. 已知技术债 / 雷区（别当成「已实现」）

1. **时间类策略的固有语义**：MONTH 只按月份数字路由（2024-03 与 2025-03 都落 `t_order_03`），DAY 只按日路由（跨月同日同表）；需要跨时间唯一定位请用 YEAR_MONTH（后缀 `yyyyMM`）。三者共用 `AbstractTimeShardingStrategy` 解析分片键，只拿到年份（如 `2024`）时无法确定月/日，会退化为全分片。
2. **脚本与实体漂移**：脚本是 `sharding_strategy` + `data_source.status`；实体是 `@Table("sharding_rule")` 且**无** `status` 字段；`sql_query` 脚本缺 `data_source_id`。按脚本建库后需按实体校正。
3. **文档滞后**：README / `EASYQUERY_USAGE.md` 仍写 `{dataSourceName, shardingKey, params}`，实际是 `{dataSourceId, sql}`。
4. **参数未绑定**：`SqlExecutorService` 用 `PreparedStatement` 却从不 `setXxx`，只能跑内联字面量 SQL。
5. **安全**：密码明文存库明文返回、接口无鉴权、可执行任意 SQL。定位是内网工具，对外暴露前必须加认证授权。
6. **并发**：`DataSourceLoader` 运行时向 `ArrayList` 增删规则，与查询线程无同步（宜改 `CopyOnWriteArrayList`）。
7. **未接线**：`ResultHandler` 的 merge/sort/page/aggregation、`TransactionManager`、`MonitorManager`、`LogManager` 都没有真实调用方。
8. **pom 杂物**：`easy-query-core/pom.xml` 末尾有多余字符（`</dependencies>s`），XML 合法但应清理。
9. **测试**：`ShardingStrategyTest`（HASH/RANGE/YEAR/MONTH/DAY/YEAR_MONTH 路由 + refresh 隔离）与
   `SelectSqlRewriterTest`（46 个用例：路由、`ORDER BY`/`LIMIT`、聚合、`DISTINCT`、JOIN 绑定表、
   回落各分支、`FAIL_FAST` 拒绝）已覆盖核心路径；本机无 Maven，`mvn test` 跑不了，可用 `javac` +
   `junit-platform-launcher` 手工运行（JDK 21 + `~/.m2` 里已有依赖）。`SelectSqlParseTest` 仍是打印型，无 CI 配置。
10. **RANGE/YEAR 的已知取舍**：比较条件会多扫边界分片（结果正确、多一次查询）；`t_order_2024` 这类 4 位后缀表也会被 RANGE 的 `\d+` 规则收进可用表，所以同一逻辑表不要同时配 RANGE 与 YEAR 规则。

---

## 10. 术语表

| 词 | 含义 |
|---|---|
| 分片键 | `sharding_rule.sharding_column`，参与分片计算的列 |
| 分片条件 | 从 WHERE 中抽出的 `SqlCondition(column, ConditionType, value)` |
| 可用表 | 数据源里形如 `<逻辑表>_<纯数字>` 的表，由 `setAvailableTables` 过滤得出 |
| 全分片 | 无法定位时的退化策略：遍历所有可用表 |
| 绑定表 | 分片列相同的 JOIN 表，与主表共用同一后缀 |
