# S1-T3 会话与租户上下文说明

日期：2026-12-09（Asia/Shanghai）

## 会话存储

- 使用 Spring Session JDBC，`SPRING_SESSION` / `SPRING_SESSION_ATTRIBUTES` 由 `V1__schema.sql` 建表，`initialize-schema=never`。
- Cookie 名为 `CDAGENT_SESSION`，`http-only=true`、`same-site=lax`；Cookie 内只保存不透明会话 ID。
- 会话属性包含 `cdagent.tenant_id`、`cdagent.user_id` 与 Spring Security `SPRING_SECURITY_CONTEXT`。
- 会话表只保存会话 ID 与属性，不含业务数据，**不参与 RLS**，也不属于租户业务表。

## 租户来源

- 登录成功后，`tenant_id` / `user_id` 只写入服务端会话。
- `TenantContextFilter` 只从 `HttpSession` 读取，`X-Tenant-Id` 请求头与 `tenantId` 参数一律忽略；`TenantContextForgeryTest` 断言伪造无效。
- 登录时先按 `tenant.code` 解析租户（`tenant` 表无 RLS），再在租户事务内查询用户。

## 会话固定防护

- 登录成功前若存在旧会话，先 `invalidate()` 再创建新会话，随后写入租户与用户属性；不依赖 Spring Security 登录过滤器。
- 登出：`invalidate()` 会话、清空 `SecurityContextHolder`，并写 `logout` 审计。

## 审计

- `AuditWriter` 为最小实现：登录成功/失败、登出均追加事件，并按租户维护 `audit.audit_chain_head` 哈希链（`sha256(prevHash + "|" + canonicalPayload)`）。
- 租户无法解析时的登录失败以 `tenant_id = null` 记录（事件表允许空租户），不写链头；T7 完善只追加约束、链校验与查询接口。
- 测试用迁移账号查询 `audit.audit_events` 断言事件存在（绕过 RLS）。

## 待确认

- 生产环境需要为 `CDAGENT_SESSION_SECRET`、签名密钥注入真实值；测试仅用固定假值。
- 引导管理员仅在 `CDAGENT_BOOTSTRAP_ENABLED=true` 且提供租户编码、用户名、≥12 位密码时创建，创建后写 `user.bootstrap` 审计。
