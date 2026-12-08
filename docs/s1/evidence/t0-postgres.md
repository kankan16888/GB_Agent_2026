# S1 数据库环境：原生 PostgreSQL 16

日期：2026-12-09（Asia/Shanghai）

## 结论

`PASS`（原生 PostgreSQL 16.14）。Docker / Compose / Testcontainers 路径仍为 `BLOCKED`，原因见 `t0-docker-install.md`。

## 安装形态

| 项 | 值 |
|---|---|
| 发行包 | EDB `postgresql-16.14-1-windows-x64-binaries.zip` |
| 安装目录 | `C:\PostgreSQL\16\pgsql` |
| 数据目录 | `C:\PostgreSQL\16\data` |
| 端口 | `55432`（仅监听 `localhost`） |
| Windows 服务 | `cdagent-pg16`（`Automatic`，`LocalSystem`） |
| 日志 | `C:\PostgreSQL\16\postgres.log` |
| 凭据文件 | `C:\PostgreSQL\16\credentials.env`（ACL 仅 Administrators/SYSTEM，未提交仓库） |

## 数据库与角色

| 对象 | 值 |
|---|---|
| 数据库 | `cdagent`，owner `cdagent_migrator` |
| 迁移角色 | `cdagent_migrator`（`rolsuper=f`、`rolbypassrls=f`） |
| 应用角色 | `cdagent_app`（`rolsuper=f`、`rolbypassrls=f`） |
| Schema | `public`、`audit`（owner `cdagent_migrator`） |

默认权限：`cdagent_migrator` 在 `public` 新建表默认授权 `cdagent_app` 的 `SELECT/INSERT/UPDATE/DELETE`；在 `audit` 默认只授权 `SELECT/INSERT`。V3 迁移会再收紧敏感表。

## 验证命令与结果

```powershell
# 服务状态
Get-Service cdagent-pg16           # Running / Automatic

# 版本
psql -h localhost -p 55432 -U postgres -d postgres -t -c "select version();"
# PostgreSQL 16.14, compiled by Visual C++ build 1944, 64-bit

# 迁移角色
psql -h localhost -p 55432 -U cdagent_migrator -d cdagent -t -c "select current_user, current_database();"
# cdagent_migrator | cdagent

# 应用角色
psql -h localhost -p 55432 -U cdagent_app -d cdagent -t -c "select current_user, current_database();"
# cdagent_app | cdagent

# 角色属性
select rolname, rolsuper, rolbypassrls from pg_roles where rolname like 'cdagent%';
# cdagent_app      | f | f
# cdagent_migrator | f | f
```

## 后续任务使用方式

后端本地启动所需环境变量从 `C:\PostgreSQL\16\credentials.env` 读取，示例（值不落库、不提交）：

```powershell
$c=@{}; Get-Content 'C:\PostgreSQL\16\credentials.env' | ForEach-Object { if ($_ -match '^([^=]+)=(.*)$') { $c[$matches[1]]=$matches[2] } }
$env:CDAGENT_DB_URL='jdbc:postgresql://localhost:55432/cdagent'
$env:CDAGENT_DB_USERNAME=$c['APP_USER']
$env:CDAGENT_DB_PASSWORD=$c['APP_PASSWORD']
$env:CDAGENT_MIGRATOR_USERNAME=$c['MIGRATOR_USER']
$env:CDAGENT_MIGRATOR_PASSWORD=$c['MIGRATOR_PASSWORD']
```

测试（Testcontainers）在 Docker 可用前仍记 `BLOCKED`；集成测试的连接配置通过同名环境变量注入。
