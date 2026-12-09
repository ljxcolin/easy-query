# 配置与凭证管理

easy-query 的**凭证类配置**（数据库地址、账号、密码、JWT 密钥、第三方 AK/SK）不再写死进仓库，
统一由**环境变量**注入，变量前缀为 `ESQ_`。

## 1. 为什么这么做

历史上 `easy-query-web/src/main/resources/` 下的 `application.yml`、`application-dev.yml`、
`application-test.yml`、`application-prod.yml` 都曾以**明文**保存过数据库地址、账号、密码和
JWT 密钥，且已进入 git 历史。**改掉文件内容不等于修复**——任何人 checkout 旧 commit 都能看到。
因此处置分两步，缺一不可：

1. **轮换**（人工，必须做）：到数据库和密钥颁发方把旧凭证作废、重新签发；
2. **外部化**（进行中）：配置文件只保留 `${ESQ_*}` 占位符，真实值走环境变量。

## 2. 环境变量清单

| 变量名 | 对应配置项 | 说明 |
|---|---|---|
| `ESQ_DB_HOST` | `spring.datasource.url` 的主机段 | 元数据库主机，dev 默认 `localhost` |
| `ESQ_DB_PORT` | `spring.datasource.url` 的端口段 | 元数据库端口，dev 默认 `3306` |
| `ESQ_DB_USERNAME` | `spring.datasource.username` | 元数据库账号 |
| `ESQ_DB_PASSWORD` | `spring.datasource.password` | 元数据库密码 |
| `ESQ_JWT_SECRET` | `easyquery.jwt.secret` | HS256 签名密钥，**≥32 字符**，否则启动即失败 |

JDBC 地址由 host / port 拼接，库名与连接参数写在配置里：

```yaml
url: jdbc:mysql://${ESQ_DB_HOST:localhost}:${ESQ_DB_PORT:3306}/easyquery?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true
```

> ⚠️ 这里的 `spring.datasource` 指 easy-query **自身元数据库**（存 `data_source` / `sharding_rule` /
> `user` 等表）。被查询的业务分片库不在这里配，由管理台录入。

## 3. 三个 profile 保持独立

**没有把 dev / test / prod 合并成一份。** 三者各自是独立文件，端口、日志级别、连接池大小、
SQL 日志开关等非敏感项可以完全不同；它们只在**凭证字段上共用同一组变量名**，运行时各自注入不同的值。

| profile | 数据源凭证 | JWT 密钥 | 可启动性 |
|---|---|---|---|
| `dev` | 带本地默认值（缺省即可连本机） | 带内置默认值 | 开箱即跑 |
| `test` | 无默认值，必须注入 | 带内置默认值 | 需注入 `ESQ_DB_*` |
| `prod` | **待处理：仍是明文** | 无默认值，必须注入 | 需注入 `ESQ_JWT_SECRET` |

两条硬规矩：

- **`prod` 不允许写任何默认值**，缺变量就启动失败，别让"忘配了但看起来正常"变成事故；
- `dev` / `test` 里的内置 JWT 密钥只用于本地跑通，**任何真实环境都不要复用**。

## 4. 注入方式

### 4.1 本地开发（Bash / Git Bash / WSL）

```bash
cp .env.example .env          # .env 已被 .gitignore 忽略
# 编辑 .env 填入真实值
set -a && source .env && set +a
mvn -pl easy-query-web spring-boot:run
```

### 4.2 本地开发（PowerShell）

```powershell
Get-Content .env | ForEach-Object {
    if ($_ -match '^\s*([^#][^=]*)=(.*)$') {
        [Environment]::SetEnvironmentVariable($matches[1].Trim(), $matches[2].Trim(), 'Process')
    }
}
mvn -pl easy-query-web spring-boot:run
```

### 4.3 IDEA 运行配置

`Run/Debug Configurations` → `Environment variables`：

```
ESQ_DB_HOST=127.0.0.1;ESQ_DB_PORT=3306;ESQ_DB_USERNAME=xxx;ESQ_DB_PASSWORD=xxx;ESQ_JWT_SECRET=<32位以上随机串>
```

生成随机密钥：

```bash
openssl rand -base64 48
```

### 4.4 容器 / 服务器

```bash
docker run --env-file .env -p 8080:8080 easy-query:latest
```

或使用编排平台的 Secret 机制（K8s Secret、云厂商 KMS），不要把 `.env` 打进镜像。

## 5. 凭证轮换清单（人工，按顺序执行）

- [ ] 在 MySQL 里改掉被泄漏账号的密码，或新建账号并停用旧账号
- [ ] 重新生成 `ESQ_JWT_SECRET`（≥32 字符）——换掉后**所有已签发 token 立即失效**，用户需重新登录
- [ ] 检查该账号是否还有其他系统在用，逐一改配置
- [ ] 确认数据库端口不对公网开放（本次同时暴露了主机地址）
- [ ] 在 GitHub 仓库开启 **Secret scanning** 与 **Push protection**（Settings → Code security）
- [ ] 检查本机与服务器上的 `.env`、启动脚本、IDE 配置是否还有旧值残留

## 6. 启动期自检

`JwtUtil` 在构造时校验密钥：为空或不足 32 字节会直接抛出带指引的异常并终止启动，
避免"密钥没配好但服务照常起来、签发的 token 实际不可信"这种隐性故障。
