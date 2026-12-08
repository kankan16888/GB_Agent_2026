# S1 证据索引

日期：2026-12-09（Asia/Shanghai）
环境：Windows + Java 21.0.13.1 + Maven 3.9.9 + Node 24.15.0 + 原生 PostgreSQL 16.14（`localhost:55432`，服务 `cdagent-pg16`）。Docker CLI 不可用，Docker / Compose / Testcontainers 路径一律 `BLOCKED`。

| 编号 | 结论 | 命令 | 证据文件 | 备注 |
| --- | --- | --- | --- | --- |
| ENV-1 Docker Desktop 安装 | BLOCKED | 安装程序日志 | `t0-docker-install.md`、`t0-docker-install.txt` | 本机无法启动 Docker Desktop，`docker` 不在 PATH |
| ENV-2 WSL2 | BLOCKED | `wsl --install` 输出 | `t0-wsl-install.txt` | 系统组件裁剪，未完成 |
| ENV-3 原生 PostgreSQL 16 | PASS | `Get-Service cdagent-pg16`、`psql -c "select version()"` | `t0-postgres.md`、`t0-pg-init.txt` | 替代 Docker/Testcontainers 的真实 PG 16 实例 |
| S1-T1 后端骨架与配置校验 | PASS | `mvn -B -f backend/pom.xml verify` | `t1-backend.txt` | 2 个测试 |
| S1-T1 前端骨架 | PASS | `npm --prefix frontend test`、`npm --prefix frontend run build` | `t1-frontend-test.txt`、`t1-frontend-build.txt` | 2 个测试，`dist/` 生成 |
| S1-T1 DSH 占位 | PASS | `npm --prefix dsh test` | `t1-dsh.txt` | 2 个测试 |
| S1-T1 Compose 静态校验 | PASS | `npm --prefix infra run validate` | `t1-compose-static.txt` | 仅校验 YAML 与环境变量声明，不启动容器 |
| S1-T1 Compose 运行校验 | BLOCKED | `docker compose -f infra/docker-compose.yml config` | `t1-compose-docker.md`、`final-compose-docker.txt` | `CommandNotFoundException` |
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
| S1-T9 Docker/Compose 运行 | BLOCKED | `docker compose -f infra/docker-compose.yml config` | `final-compose-docker.txt` | `docker` 命令不存在，未验证容器编排 |
| S1-T9 CI 首跑 | BLOCKED | GitHub Actions | `.github/workflows/ci.yml` | 工作流文件已提交，未推送远端，无运行结果 |

## 说明

- 所有“PASS”均有对应证据文件，且不含密码、密钥、完整连接串；日志中 Spring 生成的默认密码已脱敏为 `<redacted>`。
- 原生 PostgreSQL 模式通过环境变量 `CDAGENT_TEST_PG_*` 注入，测试库按 JVM 临时创建并在退出时删除。
- Docker 相关项未执行，不得视为通过；S2 前必须补齐 Compose/Testcontainers/CI 的真实运行证据。
