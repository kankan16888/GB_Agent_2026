# S1-T7 审计链说明

日期：2026-12-09（Asia/Shanghai）

## 结论

`PASS`（9 个用例 + CLI）。链式写入、篡改定位、只追加触发器、审计查询与权限拦截均通过。

## 只追加

- `V4__audit_append_only.sql` 在 `audit.audit_events` 上创建 `BEFORE UPDATE OR DELETE` 触发器，任何修改直接抛异常。
- 应用账号对 `audit.audit_events` 仅 `SELECT` / `INSERT`（V3/V4 重复收紧），无 `UPDATE` / `DELETE` 权限。
- `AuditTamperTest` 断言：触发器开启时 UPDATE 被拒绝；临时禁用触发器篡改第 2 条事件后，校验器返回 `valid=false` 且 `firstBrokenAuditId` 精确指向该事件。

## 哈希链

- `chain_hash = sha256(prev_hash + "|" + canonical_payload)`，首条 `prev_hash = "GENESIS"`。
- `payload_hash = sha256(canonical_payload)`；规范化 payload 为键排序 JSON，时间统一为 UTC Instant，毫秒以下截断到微秒，保证写入与校验可复现。
- 写入时在租户事务内 `select ... for update` 锁 `audit.audit_chain_head`，插入事件后推进链头。
- 校验器逐条重算 payload 哈希、`prev_hash` 链接与 `chain_hash`，并返回首个断链事件 ID。

## 查询与 CLI

- `GET /api/admin/audit`：需要 `AUDIT_VIEW`，支持分页与 `action` / `from` / `to` 过滤；每次查询写 `audit.viewed`。
- `POST /api/admin/audit/verify`：返回 `{valid, checked, firstBrokenAuditId}`。
- CLI：`AuditVerifyMain` 以非 Web 方式启动，输出 `valid=true checked=0 firstBrokenAuditId=null`（空链）。真实事件链与篡改定位由 `AuditTamperTest` 覆盖。

## 已留痕动作

- 登录成功 / 失败 / 登出（T3）。
- 越权访问 `security.forbidden`（T4）。
- 范围越权 `security.scope_violation`（T5）。
- 审计查看 `audit.viewed`（T7）。
- 引导管理员 `user.bootstrap`（T3）。

## 待确认

- 用户创建/改角色/停用、范围变更的审计将在 T8 管理端接口接入时补齐。
- 生产环境应定期运行 CLI 并告警 `valid=false`。
