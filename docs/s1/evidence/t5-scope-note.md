# S1-T5 范围模型说明

日期：2026-12-09（Asia/Shanghai）

## 结论

`PASS`（6 个用例）。区域展开、品类子树、空范围语义、签名防篡改/过期/租户不符、越权守卫均通过。

## 结构补充

为支持“用户可挂区域”，`V1__schema.sql` 增加 `user_region_scope (tenant_id, user_id, region_code)`：

- 门店范围 = `user_store_scope` 直接门店 ∪ `user_region_scope` 区域下全部门店。
- 品类范围 = `user_category_scope` 直接品类 ∪ 递归 CTE 向下全部后代。
- 门店或品类任一为空即空集合，**空 = 无数据，不是全量**。

## 签名上下文

- 令牌格式 `v1.<base64url(payload)>.<base64url(hmacSha256)>`，`kid = s1-2026-12`，有效期 15 分钟。
- 校验签名（常量时间比较）、`kid`、过期时间与租户一致性；篡改 payload、换租户、过期均抛 `ScopeTokenException`。
- `ScopeSnapshot.of` 输出键排序、集合排序的稳定 JSON，供签名与后续报表快照复用。

## 接口

- `GET /api/me/scope` → `{stores, categories, expiresAt}`。
- `POST /api/scope/validate` → 请求 `{stores, categories}`；超出授权返回 `403` 并写 `security.scope_violation` 审计。

## 未覆盖

- `POST /api/scope/validate` 的 HTTP 层越权用例在 T5 未单独编写；范围裁决本身与审计写入路径已实现，T8 页面联调时覆盖。
- 签名密钥当前从 `CDAGENT_SCOPE_SIGNING_KEY` 读取；测试使用固定假值。
