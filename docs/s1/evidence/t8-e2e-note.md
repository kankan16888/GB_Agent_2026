# S1-T8 端到端截图说明

- 环境：Windows 10/11 + 原生 PostgreSQL 16（服务 `cdagent-pg16`，端口 55432，替代 Docker/Testcontainers，Docker 项仍为 BLOCKED）。
- 后端：`backend/target/` 打包后的可执行 jar，监听 `8080`，启动日志见 `t8-backend-run.log`。
- 前端：`npm --prefix frontend run dev`，监听 `5173`，通过 Vite 代理 `/api` → `8080`，日志见 `t8-frontend-dev.log`。
- 截图方式：本机 Chrome `--headless=new` + CDP `Page.captureScreenshot`，为真实浏览器渲染，不是 Mock 截图。

## 流程与结果

| 步骤 | 结果 | 证据 |
| --- | --- | --- |
| 管理员登录，进入用户管理 | 显示 3 个用户（`admin_s1`、`region_demo`、`store_demo`），中文显示名正常 | `t8-users.png` |
| 范围页选中 `store_demo` | 门店已选中 `S001 上海一店`，品类为空 | `t8-scopes.png` |
| 审计页点击“校验链” | 页面显示 `valid=true，checked=9，firstBrokenAuditId=无` | `t8-audit.png` |
| 店长登录 | 顶栏徽章显示 `门店 1 · 品类 0` | `t8-badge-store.png` |
| 区域经理登录 | 顶栏徽章显示 `门店 3 · 品类 0`（EAST 区域展开 3 家门店） | `t8-badge-region.png` |

## 说明

- `store_demo`（store_manager，门店 S001）与 `region_demo`（regional_manager，区域 EAST）通过管理端 HTTP 接口创建，区域范围由 SQL 写入 `user_region_scope`；随后在浏览器中完成登录、范围查看、审计校验与徽章展示。
- 区域经理未配置品类范围，因此品类数为 0，符合“空集合 = 无数据”的语义。
- 截图内不含密码、密钥或连接串；本文件同样不记录任何口令。
