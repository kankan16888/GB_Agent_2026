# S1 证据索引

日期：2026-12-09（Asia/Shanghai）
环境：Windows + Java 21.0.13.1 + Maven 3.9.9 + Node 24.15.0 + 原生 PostgreSQL 16.14（`localhost:55432`，服务 `cdagent-pg16`）。Windows 镜像缺少 WSL/Hyper-V 组件，Docker Desktop 不可用；Docker Engine 29.10.1 运行于局域网 Rocky Linux 9.8 主机 `192.168.1.202`，Windows 通过 `DOCKER_HOST=tcp://192.168.1.202:2375` 访问。

| 编号 | 结论 | 命令 | 证据文件 | 备注 |
| --- | --- | --- | --- | --- |
| ENV-1 Docker Desktop 安装 | BLOCKED | 安装程序日志 | `t0-docker-install.md`、`t0-docker-install.txt` | Windows 镜像缺少虚拟机平台组件，Docker Desktop/WSL2 无法安装 |
| ENV-2 WSL2 | BLOCKED | `wsl --install` 输出 | `t0-wsl-install.txt` | 系统组件裁剪，未完成 |
| ENV-3 原生 PostgreSQL 16 | PASS | `Get-Service cdagent-pg16`、`psql -c "select version()"` | `t0-postgres.md`、`t0-pg-init.txt` | 保留为可选替代（Testcontainers 已可用） |
| ENV-4 局域网 Rocky Docker 主机 | PASS | `docker version`（`192.168.1.202:2375`） | `t0-docker-vm.md`、`final-docker-engine.txt` | Rocky Linux 9.8 + Docker 29.10.1，SELinux enforcing，`2375` 对局域网开放 |
| S1-T1 后端骨架与配置校验 | PASS | `mvn -B -f backend/pom.xml verify` | `t1-backend.txt` | 2 个测试 |
| S1-T1 前端骨架 | PASS | `npm --prefix frontend test`、`npm --prefix frontend run build` | `t1-frontend-test.txt`、`t1-frontend-build.txt` | 2 个测试，`dist/` 生成 |
| S1-T1 DSH 占位 | PASS | `npm --prefix dsh test` | `t1-dsh.txt` | 2 个测试 |
| S1-T1 Compose 静态校验 | PASS | `npm --prefix infra run validate` | `t1-compose-static.txt` | 仅校验 YAML 与环境变量声明，不启动容器 |
| S1-T1 Compose 运行校验 | PASS（T9 补验） | `docker compose ... config`、`up -d postgres` | `t1-compose-docker.md`、`final-compose-config.txt`、`final-compose-up.txt` | T1 时因无 Docker `BLOCKED`，T9 通过虚拟机引擎补验；使用 `infra/docker-compose.vm.yml` |
| S1-T2 Flyway 基线 | PASS | `mvn -B -f backend/pom.xml -Dtest=SchemaSmokeTest test` | `t2-migrate.txt`、`t2-schema-review.md` | 真实 PG 16 上执行 V1/V2，后续扩展到 V4 |
| S1-T3 登录、会话、租户上下文 | PASS | `mvn -B -f backend/pom.xml -Dtest=LoginFlowTest,TenantContextForgeryTest test` | `t3-auth.txt`、`t3-session-note.md` | 6 个测试；伪造租户声明被忽略 |
| S1-T4 RBAC | PASS | `mvn -B -f backend/pom.xml -Dtest=RolePermissionMatrixTest,ForbiddenAccessTest test` | `t4-matrix.txt` | 13 个测试，5 角色 × 12 权限 |
| S1-T5 范围解析与签名上下文 | PASS | `mvn -B -f backend/pom.xml -Dtest=ScopeResolverTest,ScopeContextSignerTest test` | `t5-scope.txt`、`t5-scope-note.md` | 任务当时 6 个测试；T9 回归增补店长/商品专员样例断言，见 `final-backend.txt` |
| S1-T6 RLS 强制与跨租户隔离 | PASS | `mvn -B -f backend/pom.xml -Dtest=RlsCatalogTest,TenantIsolationTest test`；授权检查 | `t6-rls.txt`、`t6-grants.txt`、`t6-regression.txt` | 真实 PG 上 ENABLE+FORCE，回归 27 个测试 |
| S1-T7 审计只追加与哈希链 | PASS | `mvn -B -f backend/pom.xml -Dtest=Audit*Test test`；`AuditVerifyMain` | `t7-audit.txt`、`t7-verify.txt`、`t7-audit-note.md` | 9 个测试；CLI 输出 `valid=true checked=0 firstBrokenAuditId=null` |
| S1-T8 管理端与范围徽章 | PASS | `npm --prefix frontend test`、`npm --prefix frontend run build`；真实浏览器端到端 | `t8-frontend-test.txt`、`t8-frontend-build.txt`、`t8-users.png`、`t8-scopes.png`、`t8-audit.png`、`t8-badge-store.png`、`t8-badge-region.png`、`t8-backend-run.log`、`t8-frontend-dev.log`、`t8-e2e-note.md` | 7 个测试；审计页校验 `valid=true checked=9` |
| S1-T9 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `final-backend.txt` | 45 个测试全部通过，见文件末尾 |
| S1-T9 前端全量回归 | PASS | `npm --prefix frontend ci`、`npm test`、`npm run build` | `final-frontend.txt`、`final-build.txt` | 7 个测试；构建有 >500 kB chunk 警告，不影响产物生成 |
| S1-T9 DSH 全量回归 | PASS | `npm --prefix dsh test` | `final-dsh.txt` | 2 个测试 |
| S1-T9 Compose 静态校验 | PASS | `npm --prefix infra run validate` | `final-compose.txt` | 输出 `compose ok` |
| S1-T9 Docker/Compose 运行 | PASS | `docker compose -f infra/docker-compose.yml -f infra/docker-compose.vm.yml --env-file infra/.env up -d postgres` | `final-docker-engine.txt`、`final-compose-config.txt`、`final-compose-up.txt`、`t0-docker-vm.md` | 容器 `healthy`，初始化角色存在；Windows `192.168.1.202:55432` 连通 |
| S1-T9 Testcontainers | PASS | `DOCKER_HOST=tcp://192.168.1.202:2375 mvn verify` | `final-testcontainers.txt` | 45 个测试全绿，Testcontainers 1.21.4 在真实容器上跑 Flyway/RLS/审计 |
| S1-T9 CI 首跑 | PASS（2026-12-09 补验） | `gh run watch 48293324033` | `ci-first-run.md` | 三个作业全部 success；链接见证据文件 |

## 说明

- 所有“PASS”均有对应证据文件，且不含密码、密钥、完整连接串；日志中 Spring 生成的默认密码已脱敏为 `<redacted>`。
- 原生 PostgreSQL 模式通过环境变量 `CDAGENT_TEST_PG_*` 注入，测试库按 JVM 临时创建并在退出时删除。
- Docker/Compose/Testcontainers 已通过局域网 Rocky Docker 主机运行验证；仅 CI 首跑仍为 `BLOCKED`，需在 S2 前补齐。
