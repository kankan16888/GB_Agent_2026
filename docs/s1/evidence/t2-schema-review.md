# S1-T2 表结构评审

日期：2026-12-09（Asia/Shanghai）

## 结论

`PASS`（真实 PostgreSQL 16.14，原生实例 `localhost:55432`）。迁移 `V1__schema.sql`、`V2__seed.sql` 均成功应用，`SchemaSmokeTest` 2 个用例通过。Docker / Testcontainers 路径仍为 `BLOCKED`。

## 逐表对照

| 表 | 设计依据 | tenant_id | 说明 |
|---|---|---|---|
| `tenant` | 9.1 租户根 | 否（根表） | 登录前按 `code` 查租户，无法依赖租户上下文，**不加 RLS** |
| `app_user` | 9.1 用户 | 是 | `unique(tenant_id, username)`；`is_cost_authorized` 供 COST_VIEW 双重条件 |
| `app_role` | 9.1 角色 | 是 | 每租户五角色；`unique(tenant_id, code)` |
| `role_permission` | 9.1 角色授权 | 是 | 复合外键 `(tenant_id, role_id)` 防跨租户引用 |
| `user_role` | 9.1 用户角色 | 是 | 复合外键约束用户与角色同租户 |
| `store` | 9.1 / 9.3 门店范围 | 是 | 含 `region_code` / `region_name` 支持区域展开 |
| `category` | 9.1 / 9.3 品类范围 | 是 | 自引用复合外键 `(tenant_id, parent_id)`；`path` 物化路径；`(tenant_id, parent_id)` 索引 |
| `user_store_scope` | 9.3 门店范围 | 是 | 主键 `(user_id, store_id)` |
| `user_category_scope` | 9.3 品类范围 | 是 | 主键 `(user_id, category_id)` |
| `erp_connection` | 9.1 / 9.7 连接 | 是 | 仅存 `secret_ciphertext bytea` 占位，种子不含真实密钥 |
| `audit.audit_events` | 9.5 全链路审计 | 是（可为空） | 独立 schema；字段含 `prev_hash` / `payload_hash` / `chain_hash`；索引 `(tenant_id, occurred_at desc)` |
| `audit.audit_chain_head` | 9.5 哈希链 | 是（主键） | 每租户一条链头，T7 写入时加锁 |
| `spring_session` / `spring_session_attributes` | 9.1 会话 | 否 | Spring Session JDBC 框架表，只存会话属性，不参与业务与 RLS |

## 例外与理由

1. **`tenant` 无 RLS**：租户根表，登录时尚未建立租户上下文，只能按 `code` 查询；其内容仅租户编码与名称。
2. **`permission` 无 `tenant_id`**：全局权限字典，角色通过 `role_permission` 引用；租户差异体现在角色授权而非权限定义。
3. **`SPRING_SESSION*` 无 `tenant_id`**：框架管理的不透明会话 ID 与属性，不含业务数据；`initialize-schema=never`，由 V1 建表。
4. **`audit_events.tenant_id` 可空**：登录失败可能发生在租户解析之前（租户编码错误），需要留痕但无有效租户 ID；存在有效租户时一律写入。

## 授权

V1 向 `cdagent_app` 授予 `public` 业务表 DML 与序列使用权；`audit.audit_events` 仅 `SELECT/INSERT`，`audit.audit_chain_head` 允许 `SELECT/INSERT/UPDATE`。RLS 策略在 T6（`V3__rls.sql`）启用，本任务未提前收紧。

## 与计划的偏差

1. Spring Boot 3.3.6 使用 Spring Framework 6.1，`JdbcClient` 无 `Builder` 内部类；测试改用 `JdbcClient.create(dataSource)`。
2. Docker 仍 `BLOCKED`，因此未引入 zonky `embedded-pg` 依赖，也未创建 `EmbeddedPgMain`：原生 PostgreSQL 16 服务 `cdagent-pg16` 已长期驻留 `55432` 端口，可直接供 T8 手工验收使用；`PostgresTestSupport` 实现“原生 PG 优先、Testcontainers 回退”两种模式，本次证据使用原生模式。
3. 未验证的部分：Testcontainers 容器启动路径、zonky 嵌入式启动路径、`docker compose up` 编排路径。

## 种子数据

- 租户 A `11111111-...`（trial-a）、租户 B `22222222-...`（trial-b）。
- 每租户五角色；12 个权限点；角色—权限映射按设计 15.2 与计划 Task 4 矩阵。
- 租户 A：门店 S001/S002/S003（华东区）、品类 C100→C110/C111 与 C200；租户 B：S101、C900。
- 不写入任何用户密码；管理员由 T3 引导程序创建。
