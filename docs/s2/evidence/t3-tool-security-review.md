# S2-T3 只读工具注册表安全评审

日期：2026-12-12（Asia/Shanghai）
范围：`backend/src/main/java/com/cdagent/mcp/`、`backend/src/main/resources/mcp/tools.json`、`GET /api/mcp/tools`

## 1. 只读边界

| 检查项 | 结论 | 证据 |
|---|---|---|
| 清单恰好 9 个工具，全部以 `erp.` 命名 | PASS | `ToolRegistryTest.manifestDeclaresExactlyNineReadOnlyTools` |
| 不注册任何写命令或原生 SQL 工具 | PASS | 清单无 `ObjectCreate/ObjectModify/ObjectDelete/ObjectSubmit/ExecuteAudit/ExecuteSQL/ExecuteWebAction/SendSMS/Import/ExecuteBatch`；启动校验对名称做写命令关键字拒绝 |
| 清单接口需登录 | PASS | `McpManifestTest.manifestRequiresLogin` 返回 401 |
| 清单不返回实现、连接信息或凭据 | PASS | 仅序列化 `name/description/input_schema`；`manifestExposesNoWriteCommandOrCredential` |
| 工具名重复、缺 Schema、缺处理器时启动失败 | PASS | `registryRejectsDuplicateToolNames`、`registryRejectsManifestThatIsNotObjectSchema`、`registryRejectsToolWithoutHandler` |

启动校验在 `ToolRegistry` 构造时执行，任何清单被改成含写命令、非 object Schema、数量不等于 9 或与处理器不一致，应用直接启动失败。

## 2. 参数与注入面

- 参数校验以 `tools.json` 的 `input_schema` 为准；`required` 缺失、类型不符、超 `maximum`、出现未声明参数（`additionalProperties: false`）一律拒绝，未进入工具处理器。
- 拒绝未声明参数意味着模型/前端无法通过参数注入 `tenantId`、`stores`、`categories`；租户与范围真相仍由 S2-T4 网关从服务端会话构造。
- `erp.query` / `erp.count` / `erp.getObject` 不接受调用方提供原生 SQL 片段。过滤条件只接受 `filters` 的字段到等值值映射：
  - 字段名必须匹配 `[A-Za-z0-9_]+` 且在当前字典版本中登记，否则抛 `UnknownFieldException`，不转发 Bos；
  - 表名必须已在字典登记，否则抛 `UnknownTableException`；
  - 字符串值以 `'` 转义（`'` → `''`），数字按十进制、布尔按 `true/false` 渲染，其余类型拒绝。
- `page_size` 上限 500，`offset` 上限 200000；超限在 Schema 层拒绝。

## 3. 范围与空集合语义

- `erp.resolveStore` / `erp.resolveCategory` 调用 `DimensionResolver`，后者在返回前执行 `ScopeGuard.requireWithin`，越权直接失败。
- 空匹配返回 `status=empty`，不得解释为全量。
- `erp.resolveProduct` 在 S2 无商品主数据，固定返回空集合并标记 `status=unavailable`，明确禁止当作“全部商品”。

## 4. 未验证与仍待网关执行的部分

| 项目 | 状态 | 说明 |
|---|---|---|
| 真实 Bos 执行 9 个工具 | BLOCKED | 无真实 Bos 凭据；契约层已由 WireMock 覆盖，真实语义待联调 |
| Bos `condition` 参数名与语法 | 未验证 | 以平台生成的受限等值条件传入，需真实环境确认；若不一致只影响取数，不影响只读边界 |
| `GetObject` 主从展开 | 未实现 | S2 以 Query 定位单行，清单描述已注明 |
| 身份、角色白名单、范围注入、限额、脱敏、审计 | 未实现（S2-T4） | T3 仅做 Schema 与分派；`invoke` 未暴露 HTTP 端点 |

结论：T3 在“可注册的工具集合与参数边界”上满足只读要求；权限与审计的强制执行属于 T4，不能以本评审替代。
