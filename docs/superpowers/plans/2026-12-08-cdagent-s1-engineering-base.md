# CDAgent S1：工程基座与租户权限执行计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付一个能登录、能区分五类账号（四类业务角色 + 租户管理员）、能按“门店集合 × 品类集合”裁决范围、能证明跨租户不可见、能留下不可篡改审计的后台；本阶段不写 Agent、不接真实 ERP 取数、不做产物与画布。

**Architecture:** Vue 3 管理端 → Java 21 / Spring Boot 3.3 BFF（Security 会话、RBAC、范围解析、审计）→ PostgreSQL 16（Flyway、RLS FORCE）。所有业务表带 `tenant_id`，租户只来自服务端会话；数据访问统一经过租户事务包装器设置 `app.tenant_id`。

**Tech Stack:** Java 21、Spring Boot 3.3、Spring Security 6、Spring JDBC（`JdbcClient`，不引入 JPA）、Flyway、PostgreSQL 16、Testcontainers 1.20（无 Docker 时用 zonky embedded-postgres 备选）、JUnit 5、Vue 3 + TypeScript + Vite + Pinia + Element Plus、Vitest、GitHub Actions。

**Spec:** [CDAgent 产品设计方案 v2.0](file:///C:/Users/Administrator/Desktop/AI%20Dev/TraeWorkSpace/CDAgent/docs/CDAgent-%E4%BA%A7%E5%93%81%E8%AE%BE%E8%AE%A1%E6%96%B9%E6%A1%88-v2.0.md)

**总计划:** [CDAgent v2.0 实施总计划](file:///C:/Users/Administrator/Desktop/AI%20Dev/TraeWorkSpace/CDAgent/docs/superpowers/plans/2026-12-08-cdagent-v2.0-master-plan.md)

**前序计划:** [S0 P0 验证计划](file:///C:/Users/Administrator/Desktop/AI%20Dev/TraeWorkSpace/CDAgent/docs/superpowers/plans/2026-12-08-cdagent-s0-p0-verification.md)（已签字，CONDITIONAL GO）

---

## Global Constraints

- 只做 S1 范围：登录、角色、范围、RLS、审计、管理端最小页面。**不写** Agent/DSH 适配、ERP 取数、指标、产物、画布、模板、导出、下钻。
- 产品代码只放 `backend/`、`frontend/`、`dsh/`、`infra/`；S0 的 `spike/` 保持只读参考，不复用为产品代码。
- 所有业务表必须有 `tenant_id`；`tenant_id` **只能**来自服务端会话，前端 header/body/query 中的任何租户参数一律忽略并留审计。
- 所有业务表 `ENABLE ROW LEVEL SECURITY` + `FORCE ROW LEVEL SECURITY`；应用账号 `NOBYPASSRLS`、非表 owner；迁移账号与运行账号分离。
- 审计只追加：应用账号对审计事件表只有 `SELECT` / `INSERT`，无 `UPDATE` / `DELETE`；哈希链校验必须可复现。
- 密钥、密码、连接串只从环境变量读取；`.env` 不提交；证据文件必须脱敏，禁止出现密码、密钥、完整连接串、真实客户数据。
- 首期只读定位不变：S1 不注册任何 ERP 写命令，`erp_connection` 只存状态与占位字段。
- 测试数据固定：
  - 租户 A `11111111-1111-1111-1111-111111111111`（`trial-a`），租户 B `22222222-2222-2222-2222-222222222222`（`trial-b`）。
  - 租户 A 门店 `S001` 上海一店、`S002` 上海二店、`S003` 杭州一店（均属华东区）；租户 B 门店 `S101`。
  - 租户 A 品类 `C100` 女装 → `C110` 上装、`C111` 裙装；`C200` 男装。租户 B 品类 `C900`。
- 每个任务结束必须提交 commit；提交信息用 `s1:` 前缀。
- 命令默认在仓库根目录、Windows PowerShell 5 下执行；每条新 shell 先注入工具链 PATH：

```powershell
$jdk='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$mvnHome='C:\Program Files\Apache\apache-maven-3.9.9'
$env:JAVA_HOME=$jdk
$env:Path="$jdk\bin;$mvnHome\bin;C:\Program Files\Git\cmd;$env:Path"
```

- PowerShell 下 Maven 的 `-Dexec.mainClass` 必须整体加引号；`exec:java` 前必须先 `compile` 或 `test-compile`。
- 证据统一存 `docs/s1/evidence/`；阶段报告存 `docs/s1/S1-验收报告.md`，签字页存 `docs/s1/S1-签字页.md`。

## Gate / 状态规则

| 状态 | 含义 | 处理 |
|---|---|---|
| PASS | 测试或证据通过，且可复现 | 可勾选出口项 |
| FAIL | 测试失败或行为不符合设计 | 阻断出口，必须修复 |
| BLOCKED | 外部依赖缺失（Docker、凭据、客户环境），无法执行 | 记录命令与原始错误；**不得记 PASS**；用本文定义的替代验证补足可验证部分 |

S1 专用判定：

- Docker 未安装时，`docker compose up` 与 Testcontainers 用例一律记 `BLOCKED`。
- 若 `-Pembedded-pg`（真实 PostgreSQL 16 二进制，非 H2）能跑通同一套 Flyway + RLS 用例，则“多租户隔离/审计”交付项可记 `PASS (embedded PG)`，同时环境项 `docker compose` 仍记 `BLOCKED`。
- 任何替代验证都必须在证据中写明“未验证的部分”，不得用单元测试替代 RLS 实测。

## 0. 执行状态（2026-12-09 更新）

S1-T1～S1-T9 已执行完成，验收结论 **CONDITIONAL GO**，详见 [S1-验收报告](../../s1/S1-验收报告.md) 与 [证据索引](../../s1/evidence/index.md)。各 Task 内的步骤复选框保留为原始执行清单，未逐项回填；实际状态以下方任务总览与验收报告为准。当前唯一遗留阻断为 CI 首跑（`feat/s1-base` 未推送远端）。

## 0.1 开工前待确认的 4 个决定

| # | 决定 | 默认值（未拍板按此执行） | 影响 |
|---|---|---|---|
| D-S1-1 | 执行基线分支 | 从 `spike/s0`（5054a88）拉出 `feat/s1-base` | 全部任务 |
| D-S1-2 | 无 Docker 的数据库验证 | 主：Testcontainers（需 Docker，当前 BLOCKED）；备：`-Pembedded-pg` 启动 zonky PostgreSQL 16 | T2/T3/T6/T7/T9 |
| D-S1-3 | 审计存储形态 | S1 同实例独立 schema `audit` + 独立角色；物理拆库推迟到 S5 | T6/T7 |
| D-S1-4 | 会话存储 | Spring Session JDBC（服务端会话，Cookie 只存不透明 ID） | T3 |

## 1. 任务总览

| ID | 任务 | 依赖 | 主要产出 | 证据 | 状态 |
|---|---|---|---|---|---|
| S1-T1 | 仓库骨架、CI、Compose、配置校验 | 无 | `backend/`、`frontend/`、`dsh/`、`infra/`、CI | `t1-*.txt` | PASS（Compose 运行由 T9 补验） |
| S1-T2 | 领域模型与 Flyway 基线 | T1 | `V1__schema.sql`、`V2__seed.sql` | `t2-*.txt` | PASS |
| S1-T3 | 登录、会话、租户上下文 | T2 | `security/`、`tenant/`、审计写入 | `t3-*.txt` | PASS |
| S1-T4 | RBAC 四角色 + 权限点 | T3 | `auth/`、权限矩阵测试 | `t4-*.txt` | PASS |
| S1-T5 | 范围模型、解析、签名上下文、快照 | T3 | `scope/`、范围裁决测试 | `t5-*.txt` | PASS |
| S1-T6 | RLS 强制 + 跨租户测试 | T2、T5 | `V3__rls.sql`、`TenantIsolationTest` | `t6-*.txt` | PASS |
| S1-T7 | 审计只追加 + 哈希链 + 查询 | T3 | 追加限制、链校验、审计查询 | `t7-*.txt` | PASS |
| S1-T8 | 管理端最小页面 | T4–T7 | 登录 + 4 个管理页 + 范围徽章 | `t8-*.png` | PASS |
| S1-T9 | 出口验收与签字 | T1–T8 | `S1-验收报告.md`、签字页 | `acceptance.md` | PASS（CI 首跑 BLOCKED） |

---

## Task 1: 仓库骨架、CI、Compose、配置校验（S1-T1）

**Files:**
- Create: `backend/pom.xml`
- Create: `backend/src/main/java/com/cdagent/CdAgentApplication.java`
- Create: `backend/src/main/java/com/cdagent/config/AppProperties.java`
- Create: `backend/src/main/java/com/cdagent/config/AppPropertiesValidator.java`
- Create: `backend/src/main/resources/application.yml`
- Create: `backend/src/main/resources/application-dev.yml`
- Create: `backend/src/test/java/com/cdagent/config/AppPropertiesValidatorTest.java`
- Create: `frontend/package.json`、`frontend/vite.config.ts`、`frontend/tsconfig.json`、`frontend/index.html`
- Create: `frontend/src/main.ts`、`frontend/src/App.vue`、`frontend/src/router/index.ts`、`frontend/src/stores/session.ts`
- Create: `frontend/src/__tests__/App.spec.ts`
- Create: `dsh/package.json`、`dsh/tsconfig.json`、`dsh/src/index.ts`、`dsh/src/smoke.test.ts`
- Create: `infra/docker-compose.yml`、`infra/.env.example`、`infra/package.json`、`infra/scripts/validate-compose.mjs`
- Create: `.github/workflows/ci.yml`

**Interfaces:**
- Consumes: 本机 JDK 21、Maven 3.9、Node 24（已就绪）。
- Produces:
  - `AppPropertiesValidator.validate(AppProperties)` 返回 `List<String>` 违规项；启动时存在违规即抛 `IllegalStateException` 并终止。
  - `AppProperties` 必填：`cdagent.db.url`、`cdagent.db.username`、`cdagent.db.password`、`cdagent.db.migrator-username`、`cdagent.db.migrator-password`、`cdagent.session.secret`、`cdagent.scope.signing-key`、`cdagent.audit.signing-key`（均从环境变量映射）。运行账号与迁移账号分离。
  - 前端 `npm run build` 产出 `dist/`；`npm test` 运行 Vitest。
  - `dsh` 仅占位包，导出 `DSH_SCAFFOLD_VERSION`，不含 Agent 逻辑。
  - `npm --prefix infra run validate` 校验 Compose YAML 可解析且引用的环境变量都在 `.env.example` 中声明。

- [ ] **Step 1: 写失败的配置校验测试**

```java
// backend/src/test/java/com/cdagent/config/AppPropertiesValidatorTest.java
package com.cdagent.config;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AppPropertiesValidatorTest {

    @Test
    void reportsEveryMissingRequiredValue() {
        var props = new AppProperties(
            new AppProperties.Db(null, null, null, null, null),
            new AppProperties.Session(null),
            new AppProperties.Scope(null),
            new AppProperties.Audit(null)
        );

        List<String> violations = AppPropertiesValidator.validate(props);

        assertTrue(violations.contains("cdagent.db.url is required"));
        assertTrue(violations.contains("cdagent.db.username is required"));
        assertTrue(violations.contains("cdagent.db.password is required"));
        assertTrue(violations.contains("cdagent.db.migrator-username is required"));
        assertTrue(violations.contains("cdagent.db.migrator-password is required"));
        assertTrue(violations.contains("cdagent.session.secret is required"));
        assertTrue(violations.contains("cdagent.scope.signing-key is required"));
        assertTrue(violations.contains("cdagent.audit.signing-key is required"));
    }

    @Test
    void rejectsShortSecrets() {
        var props = new AppProperties(
            new AppProperties.Db("jdbc:postgresql://localhost:5432/cdagent", "cdagent_app", "pwd", "cdagent_migrator", "pwd"),
            new AppProperties.Session("short"),
            new AppProperties.Scope("short"),
            new AppProperties.Audit("short")
        );

        List<String> violations = AppPropertiesValidator.validate(props);

        assertTrue(violations.contains("cdagent.session.secret must be at least 32 characters"));
        assertTrue(violations.contains("cdagent.scope.signing-key must be at least 32 characters"));
        assertTrue(violations.contains("cdagent.audit.signing-key must be at least 32 characters"));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=AppPropertiesValidatorTest test
```
Expected: FAIL —— `backend/pom.xml` 不存在。

- [ ] **Step 3: 创建后端骨架与校验器**

`backend/pom.xml` 关键内容（Spring Boot 3.3.x、Java 21、依赖 web/security/jdbc/flyway/postgresql/spring-session-jdbc/test、testcontainers）：

```xml
<parent>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-parent</artifactId>
  <version>3.3.6</version>
</parent>
<properties>
  <java.version>21</java.version>
</properties>
<dependencies>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-jdbc</artifactId></dependency>
  <dependency><groupId>org.springframework.session</groupId><artifactId>spring-session-jdbc</artifactId></dependency>
  <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-core</artifactId></dependency>
  <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId></dependency>
  <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>
  <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
  <dependency><groupId>org.springframework.security</groupId><artifactId>spring-security-test</artifactId><scope>test</scope></dependency>
  <dependency><groupId>org.testcontainers</groupId><artifactId>postgresql</artifactId><version>1.20.4</version><scope>test</scope></dependency>
</dependencies>
```

`AppProperties` 用 `@ConfigurationProperties("cdagent")` 绑定环境变量（`CDAGENT_DB_URL` 等）；`AppPropertiesValidator` 为纯静态方法，便于单测；`CdAgentApplication` 启动时调用校验器，失败直接退出。

```yaml
# backend/src/main/resources/application.yml
spring:
  datasource:
    url: ${CDAGENT_DB_URL:}
    username: ${CDAGENT_DB_USERNAME:}
    password: ${CDAGENT_DB_PASSWORD:}
  flyway:
    enabled: true
    schemas: public,audit
    user: ${CDAGENT_MIGRATOR_USERNAME:}
    password: ${CDAGENT_MIGRATOR_PASSWORD:}
  session:
    store-type: jdbc
    jdbc:
      initialize-schema: never   # 会话表由 V1__schema.sql 管理

server:
  servlet:
    session:
      cookie:
        name: CDAGENT_SESSION
        http-only: true
        same-site: lax
cdagent:
  db:
    url: ${CDAGENT_DB_URL:}
    username: ${CDAGENT_DB_USERNAME:}
    password: ${CDAGENT_DB_PASSWORD:}
    migrator-username: ${CDAGENT_MIGRATOR_USERNAME:}
    migrator-password: ${CDAGENT_MIGRATOR_PASSWORD:}
  session:
    secret: ${CDAGENT_SESSION_SECRET:}
  scope:
    signing-key: ${CDAGENT_SCOPE_SIGNING_KEY:}
  audit:
    signing-key: ${CDAGENT_AUDIT_SIGNING_KEY:}
  bootstrap:
    enabled: ${CDAGENT_BOOTSTRAP_ENABLED:false}
```

- [ ] **Step 4: 运行并确认通过**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=AppPropertiesValidatorTest test
```
Expected: `BUILD SUCCESS`，2 个测试通过。

- [ ] **Step 5: 创建前端骨架并写失败/通过测试**

文件结构：`src/main.ts` 挂载 Pinia、Router、Element Plus；`App.vue` 仅放 `<router-view/>`；路由含 `/login` 与 `/`（占位）。`src/__tests__/App.spec.ts` 断言未登录访问 `/` 被重定向到 `/login`。

Run:
```powershell
cd frontend
npm install
npm test
npm run build
```
Expected: Vitest 通过；`vite build` 成功产出 `dist/`。

- [ ] **Step 6: 创建 dsh 占位包**

`dsh/src/index.ts` 只导出常量 `DSH_SCAFFOLD_VERSION = "s1-scaffold"`；`smoke.test.ts` 断言该常量存在且 Node 主版本 ≥ 24。

Run:
```powershell
npm --prefix dsh install
npm --prefix dsh test
```
Expected: 1 个测试通过。

- [ ] **Step 7: 编写 Compose、环境变量样例与静态校验脚本**

`infra/docker-compose.yml`：`postgres:16`（含 `infra/db/init/01-roles.sql` 挂载、健康检查）、`backend`（依赖 postgres 健康）、`frontend`（Vite dev server）。密钥一律用 `${VAR:?err}` 形式，缺失即失败。

`.env.example` 列出：`POSTGRES_DB`、`POSTGRES_USER`、`POSTGRES_PASSWORD`、`CDAGENT_DB_URL`、`CDAGENT_DB_USERNAME`、`CDAGENT_DB_PASSWORD`、`CDAGENT_SESSION_SECRET`、`CDAGENT_SCOPE_SIGNING_KEY`、`CDAGENT_AUDIT_SIGNING_KEY`、`CDAGENT_MIGRATOR_USERNAME`、`CDAGENT_MIGRATOR_PASSWORD`、`CDAGENT_BOOTSTRAP_ENABLED`。

`infra/scripts/validate-compose.mjs` 用 `yaml` 包解析 Compose，抽取 `${VAR...}` 引用并与 `.env.example` 声明比对，缺失则退出码 `1`。

Run:
```powershell
npm --prefix infra install
npm --prefix infra run validate
```
Expected: 输出 `compose ok`；把 `.env.example` 中任意变量删掉再跑，必须退出码 `1`。

- [ ] **Step 8: 编写 CI**

`.github/workflows/ci.yml` 三个 job：
- `backend`：`mvn -B -f backend/pom.xml verify`（GitHub runner 自带 Docker，Testcontainers 可用）。
- `frontend`：`npm ci`、`npm test`、`npm run build`。
- `dsh`：`npm ci`、`npm test`。

- [ ] **Step 9: 记录证据并提交**

Run:
```powershell
mvn -B -f backend/pom.xml verify 2>&1 | Tee-Object docs/s1/evidence/t1-backend.txt
npm --prefix frontend test 2>&1 | Tee-Object docs/s1/evidence/t1-frontend.txt
npm --prefix infra run validate 2>&1 | Tee-Object docs/s1/evidence/t1-compose-static.txt
docker compose -f infra/docker-compose.yml config 2>&1 | Tee-Object docs/s1/evidence/t1-compose-docker.txt
```
Expected:
- 前三条成功。
- Docker 缺失时最后一条失败，文件记 `BLOCKED` 与原始错误；**不得**改为 PASS。

```powershell
git add backend frontend dsh infra .github docs/s1/evidence
git commit -m "s1: bootstrap backend frontend dsh and ci"
```

---

## Task 2: 领域模型与 Flyway 基线（S1-T2）

**Files:**
- Create: `backend/src/main/resources/db/migration/V1__schema.sql`
- Create: `backend/src/main/resources/db/migration/V2__seed.sql`
- Create: `backend/src/test/java/com/cdagent/db/SchemaSmokeTest.java`
- Create: `backend/src/test/java/com/cdagent/db/PostgresTestSupport.java`
- Create: `backend/src/test/java/com/cdagent/tools/EmbeddedPgMain.java`（dev 备用数据库，端口 55432，保持进程存活）
- Modify: `backend/pom.xml`（增加 `embedded-pg` profile 与 zonky 依赖）

**Interfaces:**
- Consumes: T1 的 Spring Boot 工程与数据源配置。
- Produces:
  - 表：`tenant`、`app_user`、`app_role`、`permission`、`role_permission`、`user_role`、`store`、`category`、`user_store_scope`、`user_category_scope`、`erp_connection`；`audit` schema 下 `audit_events`、`audit_chain_head`；Spring Session 的 `SPRING_SESSION`、`SPRING_SESSION_ATTRIBUTES` 由 V1 建表（`initialize-schema=never`）。
  - 例外说明：`tenant` 是租户根表（登录前需按 `code` 查找），不加 RLS；`permission` 是全局权限字典；`SPRING_SESSION*` 只存会话属性。三者写入 `t2-schema-review.md`。
  - 测试固定数据（租户、门店、品类、五角色、权限与角色授权）由 `V2__seed.sql` 写入。
  - `PostgresTestSupport` 提供两种启动方式：默认 Testcontainers；`-Pembedded-pg` 时使用 zonky 嵌入式 PostgreSQL 16。启动后先创建 `cdagent_migrator` / `cdagent_app` 角色，用迁移账号执行 Flyway，再返回应用账号的 `DataSource`。
  - `EmbeddedPgMain` 在 `-Pembedded-pg` 下以端口 `55432` 启动真实 PostgreSQL 16，保持进程存活，供 T8 手工验收使用。

- [ ] **Step 1: 写失败的表结构冒烟测试**

```java
// backend/src/test/java/com/cdagent/db/SchemaSmokeTest.java
package com.cdagent.db;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaSmokeTest {

    @Test
    void migrationsCreateEveryS1Table() {
        var jdbc = new JdbcClient.Builder().dataSource(PostgresTestSupport.dataSource()).build();

        List<String> tables = jdbc.sql("""
                select table_schema || '.' || table_name
                from information_schema.tables
                where table_schema in ('public', 'audit')
                """).query(String.class).list();

        assertTrue(tables.contains("public.tenant"));
        assertTrue(tables.contains("public.app_user"));
        assertTrue(tables.contains("public.app_role"));
        assertTrue(tables.contains("public.user_store_scope"));
        assertTrue(tables.contains("public.user_category_scope"));
        assertTrue(tables.contains("audit.audit_events"));
        assertTrue(tables.contains("audit.audit_chain_head"));
    }

    @Test
    void seedsTwoTenantsAndFixedReferenceData() {
        var jdbc = new JdbcClient.Builder().dataSource(PostgresTestSupport.dataSource()).build();

        assertEquals(2, jdbc.sql("select count(*) from tenant").query(Integer.class).single());
        assertEquals(5, jdbc.sql("select count(*) from app_role where tenant_id = '11111111-1111-1111-1111-111111111111'::uuid")
                .query(Integer.class).single());
        assertEquals(3, jdbc.sql("select count(*) from store where tenant_id = '11111111-1111-1111-1111-111111111111'::uuid")
                .query(Integer.class).single());
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=SchemaSmokeTest test
```
Expected: FAIL —— 表不存在或 `V1__schema.sql` 缺失；Docker 缺失时先记录 `BLOCKED` 并用 Step 6 的备选方式重跑。

- [ ] **Step 3: 写 V1 结构迁移**

必含规则：
- 所有业务表 `id uuid primary key`、`tenant_id uuid not null references tenant(id)`、`created_at timestamptz not null default now()`。
- 引用表使用复合唯一 + 复合外键，禁止跨租户引用，例如：

```sql
create table store (
  id uuid primary key,
  tenant_id uuid not null references tenant(id),
  code text not null,
  name text not null,
  region_code text not null,
  region_name text not null,
  status text not null default 'active',
  created_at timestamptz not null default now(),
  unique (tenant_id, code),
  unique (tenant_id, id)
);

create table user_store_scope (
  tenant_id uuid not null,
  user_id uuid not null,
  store_id uuid not null,
  created_at timestamptz not null default now(),
  primary key (user_id, store_id),
  foreign key (tenant_id, user_id) references app_user (tenant_id, id),
  foreign key (tenant_id, store_id) references store (tenant_id, id)
);
```

- `app_user` 必含：`username`（`unique (tenant_id, username)`）、`display_name`、`password_hash`、`status`、`is_cost_authorized boolean not null default false`。
- `category` 必含 `parent_id`、`level`、`path`（物化路径，如 `C100/C110`），并建 `(tenant_id, parent_id)` 索引。
- `erp_connection` 必含 `base_url`、`appkey`、`secret_ciphertext bytea`、`status`、`last_check_at`；S1 不写入真实密钥。
- `audit.audit_events` 字段：`audit_id`、`tenant_id`、`user_id`、`action`、`object_type`、`object_id`、`result`、`ip`、`user_agent`、`trace_id`、`detail jsonb`、`occurred_at`、`prev_hash`、`payload_hash`、`chain_hash`；`audit.audit_chain_head`：`tenant_id primary key`、`last_audit_id`、`last_hash`、`updated_at`。
- `SPRING_SESSION`、`SPRING_SESSION_ATTRIBUTES` 按 Spring Session 官方 PostgreSQL DDL 写入 V1，`SPRING_SESSION_ATTRIBUTES` 外键 `ON DELETE CASCADE`；应用账号只授予 DML。
- 索引：`app_user(tenant_id, username)`、`store(tenant_id, code)`、`category(tenant_id, parent_id)`、`audit_events(tenant_id, occurred_at desc)`。
- `permission` 为全局权限字典（无 `tenant_id`），其余业务表全部带 `tenant_id`；该例外写入 `t2-schema-review.md`。

- [ ] **Step 4: 写 V2 种子数据**

固定写入：两个租户；每租户五角色（`store_manager`、`regional_manager`、`merchandise_manager`、`merchandise_specialist`、`tenant_admin`）；12 个权限点；角色—权限映射（见 Task 4 矩阵）；租户 A 门店 `S001`/`S002`/`S003` 与品类 `C100`/`C110`/`C111`/`C200`；租户 B 门店 `S101` 与品类 `C900`。

不写入任何用户密码；管理员账号由 Task 3 的引导程序创建。

- [ ] **Step 5: 运行并确认通过（Docker 可用时）**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=SchemaSmokeTest test
```
Expected: `BUILD SUCCESS`；迁移日志显示 `Successfully applied 2 migrations`。

- [ ] **Step 6: Docker 缺失时的替代验证**

在 `backend/pom.xml` 增加 `embedded-pg` profile，引入 `io.zonky.test:embedded-postgres:2.1.0`（test scope），`PostgresTestSupport` 在该 profile 下用 `EmbeddedPostgres.builder().setPort(0).start()` 创建真实 PostgreSQL 16。

Run:
```powershell
mvn -q -f backend/pom.xml -Pembedded-pg -Dtest=SchemaSmokeTest test
```
Expected: `BUILD SUCCESS`；证据文件注明 `docker: BLOCKED / embedded-pg: PASS`，并写明“未验证 compose 启动路径”。

- [ ] **Step 7: 记录证据并提交**

```powershell
git add backend docs/s1/evidence
git commit -m "s1: add flyway schema baseline and seed data"
```

证据：`docs/s1/evidence/t2-migrate.txt`、`t2-schema-review.md`（逐表对照设计 9.1 与 9.5，列出 `permission` 无租户列的理由）。

---

## Task 3: 登录、会话、租户上下文（S1-T3）

**Files:**
- Create: `backend/src/main/java/com/cdagent/security/SecurityConfig.java`
- Create: `backend/src/main/java/com/cdagent/security/LoginController.java`
- Create: `backend/src/main/java/com/cdagent/security/TenantAuthenticationService.java`
- Create: `backend/src/main/java/com/cdagent/tenant/TenantContext.java`
- Create: `backend/src/main/java/com/cdagent/tenant/TenantContextFilter.java`
- Create: `backend/src/main/java/com/cdagent/tenant/TenantTransaction.java`
- Create: `backend/src/main/java/com/cdagent/bootstrap/AdminBootstrapRunner.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditWriter.java`（最小追加实现，T7 完善链校验）
- Create: `backend/src/test/java/com/cdagent/security/LoginFlowTest.java`
- Create: `backend/src/test/java/com/cdagent/tenant/TenantContextForgeryTest.java`

**Interfaces:**
- Consumes: T2 的 `tenant`、`app_user`、`audit_events`。
- Produces:
  - `POST /api/auth/login` 请求 `{tenantCode, username, password}`；成功 `200` 并返回 `{userId, tenantId, displayName}`；失败 `401`。
  - `POST /api/auth/logout` 成功 `204`。
  - `GET /api/me` 返回当前会话的 `tenantId`、`userId`、`displayName`、`roles`、`scope` 摘要；未登录 `401`。
  - `TenantContext.currentTenantId()` 只从会话读取；`TenantContextFilter` 在请求结束清理 ThreadLocal。
  - `TenantTransaction.execute(Supplier<T>)` 在一个事务内先执行 `select set_config('app.tenant_id', ?, true)`，再执行业务 SQL。
  - 引导账号：`CDAGENT_BOOTSTRAP_ENABLED=true` 且提供 `CDAGENT_BOOTSTRAP_TENANT_CODE`、`CDAGENT_BOOTSTRAP_ADMIN_USERNAME`、`CDAGENT_BOOTSTRAP_ADMIN_PASSWORD`（≥12 位）时创建管理员并写审计；否则跳过。

- [ ] **Step 1: 写失败的登录流程测试**

```java
// backend/src/test/java/com/cdagent/security/LoginFlowTest.java
package com.cdagent.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class LoginFlowTest {

    @Autowired MockMvc mvc;

    @Test
    void logsInAndReturnsTenantFromSessionOnly() throws Exception {
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantCode\":\"trial-a\",\"username\":\"store_a\",\"password\":\"TestPassw0rd!\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.tenantId").value("11111111-1111-1111-1111-111111111111"));
    }

    @Test
    void rejectsWrongPasswordAndAuditsFailure() throws Exception {
        mvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantCode\":\"trial-a\",\"username\":\"store_a\",\"password\":\"wrong\"}"))
            .andExpect(status().isUnauthorized());

        // 断言 audit 中出现 login.failed，见 Step 4
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=LoginFlowTest test
```
Expected: FAIL —— 端点不存在或无法认证。

- [ ] **Step 3: 实现认证与租户上下文**

要点：
- `SecurityConfig`：无状态除外；表单关闭，使用自定义 JSON 登录端点；任何请求除 `/api/auth/login` 与静态资源外均需认证；开启 CSRF（登录端点豁免，其他写接口要求 token）；会话固定攻击防护（登录后更换 session id）。
- `TenantAuthenticationService`：先按 `tenantCode` 查租户，再按 `(tenant_id, username)` 查用户，`BCryptPasswordEncoder` 校验；失败不区分“租户不存在/用户不存在/密码错误”。
- 登录成功：把 `tenant_id`、`user_id` 写入 `HttpSession`；登录失败与成功都调用 `AuditWriter.append(...)`。
- `TenantContextFilter`：从会话读取 `tenant_id` 放入 ThreadLocal；**忽略** `X-Tenant-Id`、`tenantId` 请求参数；请求结束 `TenantContext.clear()`。
- `TenantTransaction`：所有仓储层查询必须经它执行；`set_config` 使用事务局部（第三参 `true`）。
- 会话使用 Spring Session JDBC；`SPRING_SESSION*` 表由框架初始化，不含业务数据，不参与 RLS（写入 `t3-session-note.md`）。
- `AdminBootstrapRunner`：仅 dev/试点环境显式开启；密码从环境变量读取，禁止落库明文；创建后写 `user.bootstrap` 审计。

- [ ] **Step 4: 补全鉴权与审计断言并运行**

在测试中增加：
- 登录成功后 `GET /api/me` 返回租户 A；
- 请求头伪造 `X-Tenant-Id: 22222222-...` 时 `GET /api/me` 仍返回租户 A；
- 登出后 `GET /api/me` 返回 `401`；
- 直接查 `audit.audit_events` 断言存在 `login.succeeded`、`login.failed`、`logout` 三类事件（测试用迁移账号查询，绕过 RLS）。

```java
// TenantContextForgeryTest 关键断言
mvc.perform(get("/api/me")
        .header("X-Tenant-Id", "22222222-2222-2222-2222-222222222222")
        .session(session))
   .andExpect(jsonPath("$.tenantId").value("11111111-1111-1111-1111-111111111111"));
```

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=LoginFlowTest,TenantContextForgeryTest test
```
Expected: 全部通过。

- [ ] **Step 5: 记录证据并提交**

证据：`t3-auth.txt`、`t3-session-note.md`。
```powershell
git add backend docs/s1/evidence
git commit -m "s1: add login session and tenant context"
```

---

## Task 4: RBAC 四角色 + 权限点（S1-T4）

**Files:**
- Create: `backend/src/main/java/com/cdagent/auth/PermissionCode.java`
- Create: `backend/src/main/java/com/cdagent/auth/RoleCode.java`
- Create: `backend/src/main/java/com/cdagent/auth/AuthzService.java`
- Create: `backend/src/main/java/com/cdagent/auth/RequirePermission.java`
- Create: `backend/src/main/java/com/cdagent/auth/PermissionInterceptor.java`
- Create: `backend/src/test/java/com/cdagent/auth/RolePermissionMatrixTest.java`
- Create: `backend/src/test/java/com/cdagent/auth/ForbiddenAccessTest.java`
- Modify: `V2__seed.sql`（如与矩阵不一致，以本任务为准修正）

**Interfaces:**
- Consumes: T3 的登录会话、`user_role` / `role_permission` 表。
- Produces:
  - `PermissionCode`：`SESSION_CREATE`、`ARTIFACT_VIEW_OWN`、`ARTIFACT_VIEW_SCOPE`、`ARTIFACT_EXPORT`、`TEMPLATE_UPLOAD`、`TEMPLATE_MANAGE`、`SHARE_ARTIFACT`、`COST_VIEW`、`USER_MANAGE`、`SCOPE_MANAGE`、`AUDIT_VIEW`、`CONNECTION_MANAGE`。
  - `RoleCode`：`STORE_MANAGER`、`REGIONAL_MANAGER`、`MERCHANDISE_MANAGER`、`MERCHANDISE_SPECIALIST`、`TENANT_ADMIN`。
  - `AuthzService.hasPermission(userId, PermissionCode)`、`AuthzService.requireAny(...)`。
  - Spring Security authorities = 权限码；`@RequirePermission` 通过拦截器调用 `AuthzService`，拒绝返回 `403` 并写 `security.forbidden` 审计。

- [ ] **Step 1: 写失败的角色矩阵测试**

```java
// backend/src/test/java/com/cdagent/auth/RolePermissionMatrixTest.java
package com.cdagent.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RolePermissionMatrixTest {

    @ParameterizedTest(name = "{0} + {1} -> {2}")
    @CsvSource({
        "STORE_MANAGER,        ARTIFACT_EXPORT,      true",
        "STORE_MANAGER,        COST_VIEW,            false",
        "STORE_MANAGER,        USER_MANAGE,          false",
        "REGIONAL_MANAGER,     ARTIFACT_VIEW_SCOPE,  true",
        "MERCHANDISE_MANAGER,  TEMPLATE_UPLOAD,      true",
        "MERCHANDISE_MANAGER,  COST_VIEW,            true",
        "MERCHANDISE_SPECIALIST, TEMPLATE_UPLOAD,    false",
        "MERCHANDISE_SPECIALIST, SHARE_ARTIFACT,     true",
        "TENANT_ADMIN,         AUDIT_VIEW,           true",
        "TENANT_ADMIN,         CONNECTION_MANAGE,    true"
    })
    void matchesSeedMatrix(RoleCode role, PermissionCode permission, boolean expected) {
        assertEquals(expected, SeedMatrix.roleHas(role, permission));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=RolePermissionMatrixTest test
```
Expected: FAIL —— 枚举与矩阵未实现。

- [ ] **Step 3: 实现权限枚举与矩阵种子**

矩阵以设计 15.2 为准：

| 权限 | 店长 | 区域经理 | 商品主管 | 商品专员 | 管理员 |
|---|---|---|---|---|---|
| SESSION_CREATE | ✅ | ✅ | ✅ | ✅ | ✅ |
| ARTIFACT_VIEW_OWN | ✅ | ✅ | ✅ | ✅ | ✅ |
| ARTIFACT_VIEW_SCOPE | ❌ | ✅ | ✅ | ✅ | ✅ |
| ARTIFACT_EXPORT | ✅ | ✅ | ✅ | ✅ | ✅ |
| TEMPLATE_UPLOAD | ❌ | ❌ | ✅ | ❌ | ✅ |
| TEMPLATE_MANAGE | ❌ | ❌ | ✅ | ❌ | ✅ |
| SHARE_ARTIFACT | ✅（店内） | ✅（辖区） | ✅（品类） | ✅（本人/同组） | ✅（租户） |
| COST_VIEW | ❌ | 授权 | 授权 | ❌ | 授权 |
| USER_MANAGE | ❌ | ❌ | ❌ | ❌ | ✅ |
| SCOPE_MANAGE | ❌ | ❌ | ❌ | ❌ | ✅ |
| AUDIT_VIEW | ❌ | ❌ | ❌ | ❌ | ✅ |
| CONNECTION_MANAGE | ❌ | ❌ | ❌ | ❌ | ✅ |

`COST_VIEW` 需要“角色授权 + `app_user.is_cost_authorized`”双重条件；`AuthzService` 在返回该权限时必须检查用户标记。`V2__seed.sql` 的 `role_permission` 按上表写入；`SHARE_ARTIFACT` 的范围语义在 S4 落地，S1 只验证权限点存在。

- [ ] **Step 4: 实现拦截器并补越权测试**

`ForbiddenAccessTest`：店长登录后访问 `GET /api/admin/users` 必须 `403`，且 `audit_events` 出现 `security.forbidden`；管理员访问返回 `200`。

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=RolePermissionMatrixTest,ForbiddenAccessTest test
```
Expected: 全部通过。

- [ ] **Step 5: 记录证据并提交**

证据：`t4-matrix.txt`（参数化测试全量输出）。
```powershell
git add backend docs/s1/evidence
git commit -m "s1: enforce role permission matrix"
```

---

## Task 5: 范围模型、解析、签名上下文、快照（S1-T5）

**Files:**
- Create: `backend/src/main/java/com/cdagent/scope/ScopeContext.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeSnapshot.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeResolver.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeService.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeGuard.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeContextSigner.java`
- Create: `backend/src/main/java/com/cdagent/scope/ScopeController.java`
- Create: `backend/src/test/java/com/cdagent/scope/ScopeResolverTest.java`
- Create: `backend/src/test/java/com/cdagent/scope/ScopeContextSignerTest.java`

**Interfaces:**
- Consumes: T2 的 `store`、`category`、`user_store_scope`、`user_category_scope`；T3 的会话租户。
- Produces:
  - `ScopeContext(tenantId, userId, stores, categories, attributes, issuedAt, expiresAt, kid)`，集合内元素排序去重。
  - `ScopeResolver.resolve(tenantId, userId)`：门店范围直接取用户门店；品类范围取用户品类并递归包含全部后代；任一维度为空即空集合（**空 = 无数据，不是全量**）。
  - `ScopeContextSigner.sign(ScopeContext)` → `v1.<base64url(payload)>.<base64url(hmacSha256)>`；`verify(token, tenantId)` 校验签名、kid、过期、租户一致。
  - `ScopeSnapshot.of(ScopeContext)` → 稳定 JSON（键排序、集合排序），用于 S4 报表快照。
  - `ScopeGuard.requireWithin(ScopeContext allowed, List<String> stores, List<String> categories)`：请求超出授权抛 `ScopeViolationException`，映射 `403`。
  - `GET /api/me/scope` 返回当前范围；`POST /api/scope/validate` 模拟工具网关的范围裁决，超出返回 `403`。

- [ ] **Step 1: 写失败的范围解析测试**

```java
// backend/src/test/java/com/cdagent/scope/ScopeResolverTest.java
package com.cdagent.scope;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScopeResolverTest extends ScopeTestSupport {

    @Test
    void expandsRegionStoresAndCategorySubtree() {
        var ctx = service.resolve(TENANT_A, regionManagerId());

        assertEquals(java.util.List.of("S001", "S002", "S003"), ctx.stores());
        assertEquals(java.util.List.of("C100", "C110", "C111"),
                service.resolve(TENANT_A, merchManagerId()).categories());
    }

    @Test
    void emptyScopeMeansNoDataNotEverything() {
        var ctx = service.resolve(TENANT_A, userWithoutScopeId());
        assertEquals(java.util.List.of(), ctx.stores());
        assertEquals(java.util.List.of(), ctx.categories());
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=ScopeResolverTest test
```
Expected: FAIL —— 类不存在。

- [ ] **Step 3: 实现解析与签名**

- 门店解析：用户可挂门店或区域（表增加 `region_code` 支持）；区域展开为 `select code from store where tenant_id = :tenant and region_code = :region`。
- 品类解析：递归 CTE 向下展开：

```sql
with recursive tree as (
  select id, code from category
  where tenant_id = :tenant and id in (select category_id from user_category_scope where user_id = :user)
  union all
  select c.id, c.code from category c join tree t on c.parent_id = t.id
  where c.tenant_id = :tenant
)
select distinct code from tree order by code;
```

- 签名规范化：JSON 键排序、无空格、集合排序；`kid` 固定为 `s1-2026-12`；`expiresAt = issuedAt + 15min`。
- `verify` 必须重新计算签名（常量时间比较），拒绝过期、租户不符、签名不符。

- [ ] **Step 4: 写失败/通过的签名与越权测试**

```java
@Test
void rejectsTamperedAndExpiredContext() {
    var token = signer.sign(context);
    var tampered = token.replace("S001", "S003");
    assertThrows(ScopeTokenException.class, () -> signer.verify(tampered, TENANT_A));
    assertThrows(ScopeTokenException.class, () -> signer.verify(token, TENANT_B));
}

@Test
void guardRejectsOutOfScopeStore() {
    assertThrows(ScopeViolationException.class,
        () -> guard.requireWithin(storeManagerContext(), List.of("S003"), List.of()));
}
```

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=ScopeResolverTest,ScopeContextSignerTest test
```
Expected: 全部通过。

- [ ] **Step 5: 暴露接口并记录证据**

`GET /api/me/scope` 返回 `{stores, categories, expiresAt}`；`POST /api/scope/validate` 请求 `{stores:[], categories:[]}`，超出授权返回 `403` 且写 `security.scope_violation` 审计。

证据：`t5-scope.txt`（解析、签名、越权三组输出）。
```powershell
git add backend docs/s1/evidence
git commit -m "s1: add scope resolver signed context and guard"
```

---

## Task 6: RLS 强制 + 跨租户测试（S1-T6）

**Files:**
- Create: `backend/src/main/resources/db/migration/V3__rls.sql`
- Create: `infra/db/init/01-roles.sql`
- Create: `backend/src/test/java/com/cdagent/db/TenantIsolationTest.java`
- Create: `backend/src/test/java/com/cdagent/db/RlsCatalogTest.java`
- Modify: `backend/src/main/resources/application-dev.yml`（应用账号 `cdagent_app`）
- Modify: `backend/src/test/java/com/cdagent/db/PostgresTestSupport.java`（初始化角色与授权）

**Interfaces:**
- Consumes: T2 全部业务表、T3 的 `TenantTransaction`。
- Produces:
  - `cdagent_migrator`：表 owner，执行 Flyway。
  - `cdagent_app`：`NOBYPASSRLS`、非 owner；只允许 DML，不允许 DDL。
  - 所有业务表 + `audit.audit_events` 启用 `ENABLE` + `FORCE` RLS；策略按 `current_setting('app.tenant_id', true)`。
  - `TenantIsolationTest` 在应用账号下验证：租户 A 只能看到 A；未设置租户返回 0 行；跨租户写入被拒绝。

- [ ] **Step 1: 写失败的隔离测试**

```java
// backend/src/test/java/com/cdagent/db/TenantIsolationTest.java
package com.cdagent.db;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TenantIsolationTest extends RlsTestSupport {

    @Test
    void tenantSeesOnlyItsOwnRows() {
        assertEquals(3, countStoresAs(TENANT_A)); // S001,S002,S003
        assertEquals(1, countStoresAs(TENANT_B)); // S101
    }

    @Test
    void missingTenantSettingReturnsNoRows() {
        assertEquals(0, countStoresWithoutTenantSetting());
    }

    @Test
    void cannotInsertRowForAnotherTenant() {
        assertThrows(RlsViolation.class, () -> insertStoreAs(TENANT_A, TENANT_B, "S999"));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=TenantIsolationTest test
```
Expected: FAIL —— 未启用 RLS 时测试 1 可能通过但测试 2/3 失败；Docker 缺失时记 `BLOCKED` 并改用 `-Pembedded-pg`。

- [ ] **Step 3: 写角色与 RLS 迁移**

`infra/db/init/01-roles.sql`：创建 `cdagent_migrator`、`cdagent_app`（`NOBYPASSRLS`），把 app 账号加入连接白名单；Compose 的 postgres 初始化时执行。

`V3__rls.sql` 对表清单逐一启用并建策略：

```sql
do $$
declare t text;
begin
  foreach t in array array[
    'app_user','app_role','role_permission','user_role','store','category',
    'user_store_scope','user_category_scope','erp_connection'
  ] loop
    execute format('alter table %I enable row level security', t);
    execute format('alter table %I force row level security', t);
    execute format('drop policy if exists tenant_isolation on %I', t);
    execute format($f$
      create policy tenant_isolation on %I
      using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
      with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    $f$, t);
  end loop;
end $$;

alter table audit.audit_events enable row level security;
alter table audit.audit_events force row level security;
create policy tenant_isolation on audit.audit_events
  using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
  with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

revoke all on audit.audit_events from cdagent_app;
grant select, insert on audit.audit_events to cdagent_app;
revoke delete on app_user, store, category, app_role from cdagent_app;
grant delete on user_store_scope, user_category_scope to cdagent_app;
grant select, insert, update, delete on spring_session, spring_session_attributes to cdagent_app;
```

`tenant`、`permission`、`SPRING_SESSION*` 不参与 RLS，理由见 T2 例外说明；应用账号仍不得对 `tenant` 做写操作（只 `select`）。

`RlsCatalogTest` 查询 `pg_class.relrowsecurity` / `relforcerowsecurity`，断言清单内每张表均为 `true`。

- [ ] **Step 4: 运行并确认通过**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=TenantIsolationTest,RlsCatalogTest test
```
Expected: 全部通过；证据记录应用账号名、`relforcerowsecurity` 查询结果、未设置租户时的行数 `0`。

- [ ] **Step 5: 记录证据并提交**

证据：`t6-rls.txt`（含 Docker/embedded 状态）、`t6-grants.txt`（`\dp` 等价的权限查询结果）。
```powershell
git add backend infra docs/s1/evidence
git commit -m "s1: enforce postgres rls and tenant isolation tests"
```

---

## Task 7: 审计只追加 + 哈希链 + 查询（S1-T7）

**Files:**
- Create: `backend/src/main/java/com/cdagent/audit/AuditChain.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditEvent.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditRepository.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditChainVerifier.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditVerifyMain.java`
- Create: `backend/src/main/java/com/cdagent/audit/AuditAdminController.java`
- Create: `backend/src/main/resources/db/migration/V4__audit_append_only.sql`
- Create: `backend/src/test/java/com/cdagent/audit/AuditChainTest.java`
- Create: `backend/src/test/java/com/cdagent/audit/AuditTamperTest.java`
- Create: `backend/src/test/java/com/cdagent/audit/AuditQueryTest.java`

**Interfaces:**
- Consumes: T3 的 `AuditWriter` 调用点、T6 的审计表与角色授权。
- Produces:
  - `AuditChain.next(prevHash, canonicalPayload)` → `sha256Hex(prevHash + "|" + canonicalPayload)`；首条 `prevHash = "GENESIS"`。
  - `AuditWriter.append(AuditEvent)`：同一事务内锁定 `audit_chain_head`（`select ... for update`），插入事件并更新链头。
  - `AuditChainVerifier.verify(tenantId)` → `{valid, checked, firstBrokenAuditId}`。
  - `GET /api/admin/audit?page=&size=&action=&from=&to=`（需 `AUDIT_VIEW`）。
  - `POST /api/admin/audit/verify`（需 `AUDIT_VIEW`）返回校验结果。
  - 查看审计本身写 `audit.viewed`。

- [ ] **Step 1: 写失败的链与追加限制测试**

```java
// backend/src/test/java/com/cdagent/audit/AuditChainTest.java
package com.cdagent.audit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuditChainTest {

    @Test
    void chainsEventsAndDetectsFirstBrokenLink() {
        String h1 = AuditChain.next("GENESIS", "{\"action\":\"login.succeeded\"}");
        String h2 = AuditChain.next(h1, "{\"action\":\"scope.changed\"}");

        assertNotEquals(h1, h2);
        assertEquals(h1, AuditChain.next("GENESIS", "{\"action\":\"login.succeeded\"}"));
    }
}
```

`AuditTamperTest`：写入 3 条事件后，用迁移账号 `disable trigger` 篡改第 2 条 `detail`，再启用触发器；`verify` 必须返回 `valid=false` 且 `firstBrokenAuditId` 为第 2 条。

`AuditQueryTest`：店长访问 `GET /api/admin/audit` 返回 `403`；管理员访问 `200`；访问后新增 `audit.viewed`。

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=AuditChainTest,AuditTamperTest,AuditQueryTest test
```
Expected: FAIL。

- [ ] **Step 3: 实现链、写入与查询**

规范化 payload 固定字段顺序：`audit_id|tenant_id|user_id|action|object_type|object_id|result|trace_id|occurred_at|detail`；`detail` 用稳定 JSON（键排序）。时间统一 `Instant` 存 `timestamptz`，序列化用 `yyyy-MM-dd'T'HH:mm:ss.SSSXXX`。

`V4__audit_append_only.sql`：

```sql
create or replace function audit.forbid_mutation() returns trigger
language plpgsql as $$
begin
  raise exception 'audit.audit_events is append-only';
end $$;

drop trigger if exists audit_events_no_mutation on audit.audit_events;
create trigger audit_events_no_mutation
before update or delete on audit.audit_events
for each row execute function audit.forbid_mutation();
```

同时在迁移中再次确认 `cdagent_app` 对 `audit.audit_events` 仅 `select, insert`。

- [ ] **Step 4: 覆盖关键动作并运行**

S1 必须留痕：登录成功/失败/登出、用户创建/改角色、范围变更、审计查看、越权尝试。用测试逐项触发并断言 `audit_events` 行数与 `action`。

Run:
```powershell
mvn -q -f backend/pom.xml -Dtest=AuditChainTest,AuditTamperTest,AuditQueryTest test
mvn -q -f backend/pom.xml compile
mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.audit.AuditVerifyMain" exec:java
```
Expected: 测试通过；CLI 输出 `valid=true`。

- [ ] **Step 5: 记录证据并提交**

证据：`t7-audit.txt`、`t7-tamper.txt`、`t7-grants.txt`。
```powershell
git add backend docs/s1/evidence
git commit -m "s1: add append-only audit chain and verification"
```

---

## Task 8: 管理端最小页面（S1-T8）

**Files:**
- Create: `backend/src/main/java/com/cdagent/admin/AdminUserController.java`
- Create: `backend/src/main/java/com/cdagent/admin/AdminUserService.java`
- Create: `backend/src/main/java/com/cdagent/admin/AdminConnectionController.java`
- Create: `backend/src/main/java/com/cdagent/admin/AdminAuditController.java`
- Create: `frontend/src/api/http.ts`、`frontend/src/api/admin.ts`、`frontend/src/api/auth.ts`
- Create: `frontend/src/layouts/AppShell.vue`
- Create: `frontend/src/components/ScopeBadge.vue`
- Create: `frontend/src/views/LoginView.vue`
- Create: `frontend/src/views/admin/UsersView.vue`
- Create: `frontend/src/views/admin/ScopesView.vue`
- Create: `frontend/src/views/admin/ConnectionStatusView.vue`
- Create: `frontend/src/views/admin/AuditView.vue`
- Create: `frontend/src/__tests__/ScopeBadge.spec.ts`
- Create: `frontend/src/__tests__/AdminGuard.spec.ts`
- Modify: `frontend/src/router/index.ts`

**Interfaces:**
- Consumes: T3 的 `/api/me`、T4 权限、T5 范围、T7 审计。
- Produces:
  - `GET/POST /api/admin/users`、`PUT /api/admin/users/{id}/roles`、`PUT /api/admin/users/{id}/scope`、`POST /api/admin/users/{id}/reset-password`（均需 `USER_MANAGE`）。
  - `GET /api/admin/connection`（需 `CONNECTION_MANAGE`），只返回 `{configured, status, lastCheckAt}`，不返回密钥。
  - 页面：登录；用户（列表/新建/改角色/停用）；范围（按用户配置门店与品类）；连接状态；审计（分页/筛选/校验按钮）。
  - 顶栏 `ScopeBadge` 始终显示当前范围：`门店 3 · 品类 4`；管理员显示 `全部（租户）`。

- [ ] **Step 1: 写失败的前端测试**

```ts
// frontend/src/__tests__/ScopeBadge.spec.ts
import { mount } from '@vue/test-utils';
import { describe, expect, it } from 'vitest';
import ScopeBadge from '../components/ScopeBadge.vue';

describe('ScopeBadge', () => {
  it('shows store and category counts', () => {
    const wrapper = mount(ScopeBadge, {
      props: { stores: ['S001', 'S002', 'S003'], categories: ['C100', 'C110'] },
    });
    expect(wrapper.text()).toContain('门店 3');
    expect(wrapper.text()).toContain('品类 2');
  });
});
```

`AdminGuard.spec.ts`：未登录访问 `/admin/users` 必须重定向 `/login`；店长（无 `USER_MANAGE`）访问必须显示 `403` 页面。

- [ ] **Step 2: 运行并确认失败**

Run:
```powershell
npm --prefix frontend test
```
Expected: FAIL —— 组件与守卫不存在。

- [ ] **Step 3: 实现后端管理接口**

要点：
- `AdminUserService.create`：同一事务内创建用户、绑定角色、写范围、写审计 `user.created`；密码用 BCrypt；用户名重复返回 `409`。
- 修改角色/范围写审计 `user.roles_changed` / `scope.changed`，并带旧值与新值摘要。
- 禁用用户写 `user.disabled`，同时删除其所有会话（Spring Session 按 principal 查找并失效）。
- `AdminConnectionController` 仅读 `erp_connection` 状态；S1 无真实密钥，返回 `configured=false`。
- 所有接口 `@RequirePermission`；任何跨租户 ID 均按 `404` 处理。

- [ ] **Step 4: 实现前端页面**

- `http.ts`：`credentials: 'include'`、CSRF token 读取、`401` 跳登录、`403` 展示无权限。
- `LoginView.vue`：租户编码、用户名、密码；登录成功跳 `/admin/users`（管理员）或 `/`（其他角色占位提示）。
- `UsersView.vue`：表格 + 新建弹窗 + 角色多选 + 停用。
- `ScopesView.vue`：选择用户 → 勾选门店/品类 → 保存。
- `ConnectionStatusView.vue`：显示“未配置”，不展示密钥。
- `AuditView.vue`：分页表格 + 动作筛选 + “校验链”按钮，展示 `valid` 与 `firstBrokenAuditId`。
- `ScopeBadge.vue`：接收 `stores`、`categories` 数组；管理员传 `all=true`。
- 路由守卫：未登录 → `/login`；无权限 → `/403`。

- [ ] **Step 5: 运行测试与构建**

Run:
```powershell
npm --prefix frontend test
npm --prefix frontend run build
```
Expected: 全部通过，`dist/` 生成。

- [ ] **Step 6: 运行并截图（需数据库可用）**

启动顺序（无 Docker 时用 embedded PG）：

```powershell
# 终端 1：无 Docker 时启动嵌入式 PostgreSQL 16（端口 55432）
mvn -q -f backend/pom.xml -Pembedded-pg test-compile
mvn -q -f backend/pom.xml -Pembedded-pg "-Dexec.mainClass=com.cdagent.tools.EmbeddedPgMain" "-Dexec.classpathScope=test" exec:java

# 终端 2：启动后端（dev profile）
$env:CDAGENT_DB_URL='jdbc:postgresql://localhost:55432/cdagent'
$env:CDAGENT_DB_USERNAME='cdagent_app'
$env:CDAGENT_DB_PASSWORD='<本地测试密码>'
mvn -q -f backend/pom.xml spring-boot:run "-Dspring-boot.run.profiles=dev"

# 终端 3：启动前端
npm --prefix frontend run dev
```

用浏览器完成：管理员登录 → 新建店长并配置范围 → 店长登录看到不同徽章 → 管理员查看审计并校验链。截图存 `docs/s1/evidence/t8-users.png`、`t8-scopes.png`、`t8-audit.png`、`t8-badge-store.png`、`t8-badge-region.png`。

若数据库无法启动（Docker 缺失且 embedded PG 下载失败），截图与端到端流程记 `BLOCKED`，仅保留 Vitest 与 build 证据；**不得**用 Mock 截图冒充真实流程。

- [ ] **Step 7: 提交**

```powershell
git add backend frontend docs/s1/evidence
git commit -m "s1: add admin console and scope badge"
```

---

## Task 9: S1 出口验收与签字（S1-T9）

**Files:**
- Create: `docs/s1/S1-验收报告.md`
- Create: `docs/s1/S1-签字页.md`
- Create: `docs/s1/evidence/index.md`

**Interfaces:**
- Consumes: T1–T8 全部证据。
- Produces: 可评审的验收报告、证据索引、签字页；每条结论附命令与证据路径。

- [ ] **Step 1: 全量回归**

Run:
```powershell
mvn -B -f backend/pom.xml verify 2>&1 | Tee-Object docs/s1/evidence/final-backend.txt
npm --prefix frontend ci
npm --prefix frontend test 2>&1 | Tee-Object docs/s1/evidence/final-frontend.txt
npm --prefix frontend run build 2>&1 | Tee-Object docs/s1/evidence/final-build.txt
npm --prefix dsh test 2>&1 | Tee-Object docs/s1/evidence/final-dsh.txt
npm --prefix infra run validate 2>&1 | Tee-Object docs/s1/evidence/final-compose.txt
docker compose -f infra/docker-compose.yml config 2>&1 | Tee-Object docs/s1/evidence/final-compose-docker.txt
```
Expected: 除 Docker 相关项外全部通过；Docker 项记 `BLOCKED` 并附原始错误。

- [ ] **Step 2: 生成证据索引**

`docs/s1/evidence/index.md` 表格列：编号、结论（PASS/FAIL/BLOCKED）、命令、证据文件、备注（是否 embedded PG）。

- [ ] **Step 3: 写验收报告**

`docs/s1/S1-验收报告.md` 必含：
- 环境与版本（Java、Maven、Node、PostgreSQL 来源、Docker 状态）。
- S1-T1～T8 逐项结论与证据链接。
- 出口检查表（见下）逐项结论。
- BLOCKED 清单：`docker compose up`、Testcontainers 路径、真实 ERP 连接配置（S1 不需要）、CI 首跑结果。
- 与设计的偏差：审计同实例独立 schema（D-S1-3）、会话表由框架管理、`permission` 为全局字典。
- 结论：`GO` / `CONDITIONAL GO` / `NO-GO`，并写明条件。

- [ ] **Step 4: 写签字页并停下**

签字页字段与 S0 一致：结论、条件、责任人、日期、范围确认。**写完即停止，等待用户签字，不自动进入 S2。**

- [ ] **Step 5: 提交**

```powershell
git add docs/s1
git commit -m "docs: publish s1 acceptance report"
```

---

## 2. S1 出口检查

- [x] A2 多租户隔离：应用账号下租户 A/B 互查 0 行；未设置 `app.tenant_id` 返回 0 行；跨租户写入被拒绝。
- [x] A3 审计：登录、登出、失败登录、用户变更、范围变更、审计查看、越权尝试 100% 留痕；链校验 `valid=true`。
- [x] 审计账号对 `audit.audit_events` 无 `UPDATE` / `DELETE`；触发器阻止修改；篡改可被 `firstBrokenAuditId` 定位。
- [x] 四类业务角色的范围样例全部正确：店长 `S001`；区域经理 `S001/S002/S003`；商品主管 `C100` 树；商品专员 `S001 + C110`。
- [x] 空范围返回空集合，不得解释为“全部”。
- [x] 伪造 `X-Tenant-Id` / `tenantId` 参数无效，且被审计（已登录场景）。
- [x] 前端顶栏始终显示范围徽章；无权限路由显示 `403`。
- [x] `docker compose up -d` 一条命令启动：通过局域网 Rocky Docker 主机验证（需附加 `infra/docker-compose.vm.yml`）。
- [x] `mvn -B verify`、`npm test`、`npm run build`、`npm --prefix dsh test`、`npm --prefix infra run validate` 全绿。
- [x] CI 工作流文件存在，首次推送后结果记录到证据——已解除：run `48293324033`，backend/frontend/dsh 全部 success，见 `docs/s1/evidence/ci-first-run.md`。

## 3. S1 不做（防止范围蔓延）

- 不写 `AgentRuntime`、DSH 适配器、SSE、会话消息。
- 不接真实 Bos，不写 `erp.query`，不建指标字典与聚合。
- 不建 Artifact、画布、模板、导出、下钻、分享。
- 不做异步任务、缓存、限流、告警。
- 不做 SaaS 自助开通、计费、平台运营后台。

## 4. 风险与应对

| 风险 | 触发信号 | 应对 |
|---|---|---|
| Docker 长期缺失 | `docker compose config` 持续失败 | embedded PG 作为交付验证；Compose/CI 路径记 BLOCKED，S2 前必须解决 |
| embedded PG 下载失败 | Maven 无法拉取 `embedded-postgres-binaries-windows-amd64` | 改用客户/本机安装的 PostgreSQL 16，连接串走环境变量 |
| RLS 被表 owner 绕过 | `relforcerowsecurity=false` 或应用账号是 owner | `RlsCatalogTest` 阻断；迁移与运行账号严格分离 |
| 审计链并发断链 | 并发写入时链头冲突 | `select ... for update` 锁链头；并发测试断言无重复 `prev_hash` |
| 范围语义被误解 | 空范围被当成全量 | 单测固定“空 = 无数据”；管理端保存空范围需二次确认 |
| 前端权限只做隐藏 | 直接调接口可越权 | 后端 `@RequirePermission` 为唯一裁决点，前端只做展示 |
