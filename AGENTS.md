# AGENTS.md

本文件面向在本仓库工作的 AI 编码代理与人类开发者，说明项目目标、目录边界、硬性约束、命令与验收规则。开始任何任务前必须先读完本文件；若与代码现状冲突，以本文档与《CDAgent 产品设计方案 v2.0》为准，并在提交说明中记录偏差。

## 1. 项目速览

CDAgent 是面向伯俊（Burgeon）ERP 客户的多租户 Web Agent 工作台：用户用自然语言查销售/库存/商品数据，平台生成明细表、聚合表、HTML 报表并支持下钻、模板填充与导出。

- 产品形态：三栏式工作台（对话流 + 产物画布 + 侧边栏），不是单一聊天页。
- 首期只读：不写 ERP、不做归因分析、不做 PDF。
- 当前阶段：S0（P0 验证）已完成，结论 `CONDITIONAL GO`；正在执行 S1（工程基座与租户权限）。
- 当前分支：`feat/s1-base`（从 `spike/s0` 拉出）。产品代码尚未落地，S1-T1 之前 `backend/`、`frontend/`、`dsh/` 均不存在。

## 2. 文档权威顺序

1. [产品设计方案 v2.0](docs/CDAgent-产品设计方案-v2.0.md) —— 唯一有效设计主文档。
2. [v2.0 实施总计划](docs/superpowers/plans/2026-12-08-cdagent-v2.0-master-plan.md) —— 阶段划分、门禁与顺序。
3. 当前阶段子计划，例如 [S1 工程基座计划](docs/superpowers/plans/2026-12-08-cdagent-s1-engineering-base.md) —— 逐任务步骤与验收命令。
4. [开发任务拆解 v2.0](docs/CDAgent-开发任务拆解-v2.0.md) —— 任务清单（323 项 + 7 门），不直接作为执行顺序。
5. [P0 验证报告](docs/p0/P0-验证报告.md) —— 已确认的事实与 BLOCKED 项。

`v1.0`、`v0.2` 文档与 `docs/superpowers/specs/` 下的旧薄切片设计仅为历史参考，不得作为实施依据。

## 3. 目录结构与禁区

```
AGENTS.md    本文件，AI 代理与本仓库开发者的协作约定
.gitignore   构建产物、依赖与本地环境文件的忽略规则
backend/     Spring Boot BFF（S1-T1 起创建，当前不存在）
frontend/    Vue 3 管理端 / 工作台（S1-T1 起创建，当前不存在）
dsh/         DSH Harness 适配层（S1-T1 仅占位，当前不存在）
infra/       当前只有 scripts/check-env.ps1；docker-compose.yml、.env.example、db/init 在 S1-T1/T6 创建
docs/        设计、计划、证据、验收报告（现有 docs/p0/、docs/s1/、docs/superpowers/）
spike/       S0 探针，只读参考（含 Maven 与 dsh 子工程）
伯俊(Burgeon)接口开发文件/  原始接口文档，只读
```

当前仓库根目录实际只有 `AGENTS.md`、`.gitignore`、`docs/`、`infra/scripts/`、`spike/` 与接口文档；`.github/` 工作流在 S1-T1 创建。

规则：

- 产品代码只放 `backend/`、`frontend/`、`dsh/`、`infra/`。`spike/` 不得复用为产品代码。
- 不提交 `target/`、`node_modules/`、`.env`、真实密钥、真实客户数据。
- 证据文件必须脱敏，禁止出现密码、密钥、完整连接串。

## 4. 技术栈

| 层       | 选型                                                                                                         |
| ------- | ---------------------------------------------------------------------------------------------------------- |
| 后端      | Java 21、Spring Boot 3.3、Spring Security 6、Spring JDBC `JdbcClient`（**不引入 JPA**）、Flyway、Spring Session JDBC |
| 数据库     | PostgreSQL 16，RLS `ENABLE + FORCE`，Testcontainers；无 Docker 时用 `-Pembedded-pg`（zonky PostgreSQL 16）         |
| 前端      | Vue 3 + TypeScript + Vite + Pinia + Element Plus + Vitest                                                  |
| Harness | Node 24 + DSH（锁定版本，通过 `AgentRuntime` 适配层接入）                                                                |
| 测试      | JUnit 5、MockMvc、Vitest、Playwright（S4 起）                                                                    |
| 编排      | Docker Compose、GitHub Actions                                                                              |

## 5. 环境与命令（Windows PowerShell 5）

每条新 shell 先注入工具链 PATH：

```powershell
$jdk='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$mvnHome='C:\Program Files\Apache\apache-maven-3.9.9'
$env:JAVA_HOME=$jdk
$env:Path="$jdk\bin;$mvnHome\bin;C:\Program Files\Git\cmd;$env:Path"
```

常用命令：

```powershell
# 环境自检（git/java/mvn/node/npm/docker）
powershell -ExecutionPolicy Bypass -File infra/scripts/check-env.ps1

# S0 探针（只读参考，可用于回归）
# 无 Docker 时 RlsProbeTest 会报 ERROR：RLS 项记 BLOCKED，其余用例应通过
mvn -q -f spike/pom.xml test
npm --prefix spike/dsh test

# S1 起的产品工程（T1 创建后可用）
mvn -B -f backend/pom.xml verify
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix dsh test
npm --prefix infra run validate
docker compose -f infra/docker-compose.yml config
```

PowerShell 注意事项：

- 不支持 `&&`，用 `;` 或 `if ($LASTEXITCODE -eq 0) { ... }`。
- `-Dexec.mainClass` 必须整体加引号；`exec:java` 前必须先 `compile` 或 `test-compile`。
- Docker Desktop 未启动时，所有 Compose / Testcontainers 项记 `BLOCKED`，不得改写为 PASS。

## 6. 不可违背的硬约束

### 6.1 租户与权限

- 所有业务表必须有 `tenant_id`；`tenant_id` **只能**来自服务端会话。
- 忽略并审计请求头/参数中的 `X-Tenant-Id`、`tenantId` 等租户声明。
- 所有业务表 `ENABLE ROW LEVEL SECURITY` + `FORCE ROW LEVEL SECURITY`。
- 迁移账号（`cdagent_migrator`，表 owner）与运行账号（`cdagent_app`，`NOBYPASSRLS`、非 owner）严格分离。
- 数据访问统一经过 `TenantTransaction`，在事务内 `select set_config('app.tenant_id', ?, true)`。
- 权限裁决只在后端；前端隐藏按钮不算鉴权。

### 6.2 数据范围

- 范围 = 门店集合 × 品类集合，两维度同时生效。
- 服务端展开（区域 → 门店、父品类 → 全部后代），模型不得自行扩大范围。
- **空集合 = 无数据，不是全量**。
- 越权即拒绝（403），不允许静默缩小后继续。
- 范围在 BFF、工具网关、汇总、渲染四处执行。

### 6.3 审计

- 审计只追加：应用账号对 `audit.audit_events` 只有 `SELECT` / `INSERT`，无 `UPDATE` / `DELETE`，并由触发器阻止修改。
- 哈希链：`sha256(prevHash + "|" + canonicalPayload)`，首条 `prevHash = "GENESIS"`；写入时锁 `audit_chain_head`。
- 必留痕：登录成功/失败/登出、用户创建/改角色/停用、范围变更、审计查看、越权尝试、工具调用、产物生成。
- 篡改必须能被 `firstBrokenAuditId` 定位。

### 6.4 只读与业务数字

- 首期不注册任何 ERP 写命令；`erp_connection` 只存状态与占位，不存明文密钥。
- 业务数字只能来自工具返回；模型不推算、不补全、不编造。
- Bos `Query` 不支持聚合，全部在平台本地汇总；`ad_sql` 已退场。

### 6.5 DSH 边界

DSH 只负责理解、规划、工具调用、多步编排、流式输出与记忆。明确禁止：

- 直连 PostgreSQL / ERP，拼原生 SQL 或 Bos 条件表达式；
- 持有密钥、裁决权限、写审计、生成业务数字；
- 绕过工具网关访问网络或文件系统。

业务只依赖 `AgentRuntime` 适配层，不直接依赖 DSH 专有 API；DSH 版本必须锁定。

### 6.6 工程护栏

产品不限制用户表达查询规模，但必须落实：单页 100 行、单查询 200,000 行 / 100MB、工具超时 60s、单轮 10min、每租户并发 10、每用户并发 2；超阈值自动转异步，部分失败必须明确标注。

### 6.7 HTML 与模板安全

- 自包含 HTML：无外部资源，XSS 转义，CSP 默认无来源，HMAC 签名防篡改。
- 下钻令牌短期签名；回跳必须重新校验身份、租户、范围。
- 模板填充保留 Excel 原有合并单元格与样式；HTML 块克隆与注入必须转义。

## 7. 开发工作流

1. **按计划执行**：先读当前阶段子计划的 Task 与出口条件，不自行扩大范围。
2. **测试先行**：每个任务先写失败测试，确认失败原因正确，再实现到通过。
3. **一任务一提交**：S1 提交信息用 `s1:` 前缀，S0 探针用 `spike:`，文档用 `docs:`。
4. **留证据**：命令输出写入对应 `docs/<阶段>/evidence/`，失败/BLOCKED 也要留原始错误。
5. **门禁即停**：到达阶段验收（如 S1-T9 签字页）时写完即停，等待人工签字，不自动进入下一阶段。
6. **不承诺日期**：BLOCKED 项未解除前，不承诺演示时间。

### 状态判定

| 状态      | 含义                     | 处理                 |
| ------- | ---------------------- | ------------------ |
| PASS    | 测试或证据通过且可复现            | 可勾选出口项             |
| FAIL    | 测试失败或行为不符设计            | 阻断出口，必须修复          |
| BLOCKED | 外部依赖缺失（Docker、凭据、客户环境） | 记录命令与原始错误；不得记 PASS |

任何替代验证必须写明“未验证的部分”；不得用单元测试替代 RLS 实测，不得用 Mock 截图冒充真实流程。

## 8. 编码约定

以下约定自 S1 起生效。涉及尚未创建的文件（`backend/`、`frontend/`、`infra/.env.example`、`AppPropertiesValidator`、`src/api/http.ts` 等）时，以对应任务创建后的实现为准。

- 后端包结构：`com.cdagent.{config,security,tenant,auth,scope,audit,admin,artifact,...}`，按能力分包。
- 数据访问用 `JdbcClient`；SQL 写在仓储层，不散落在 Controller。
- 数据库变更只通过 Flyway 版本化迁移（`V<n>__desc.sql`），禁止手工改库。
- 前端 API 统一走 `src/api/http.ts`（`credentials: 'include'`、CSRF、401/403 统一处理）。
- 前端路由守卫只做体验层拦截，权限真相在后端。
- 配置只从环境变量读取；新增配置必须同步 `infra/.env.example` 与 `AppPropertiesValidator`。
- 不新增无必要的抽象、兼容层或未使用的导出；改动范围贴合任务。

## 9. 明确不做（防止范围蔓延）

- 不写 Agent/DSH 适配、SSE、ERP 取数、指标、产物、画布、模板、导出、下钻——除非当前阶段计划明确包含。
- 不引入多 Agent 路由、归因分析、预测补货、PDF、公网分享外链。
- 不做 SaaS 自助开通、计费、平台运营后台。
- 不在未接入范围与审计前接触真实客户数据。
- 不复用 `spike/` 代码到产品路径。

## 10. 交付前自检

- [ ] 改动仅覆盖当前任务范围，未触碰禁区。
- [ ] 新增/修改的行为有对应测试，且本地可复现。
- [ ] 无密钥、密码、连接串、真实客户数据进入代码或证据。
- [ ] 租户、范围、审计相关的改动已覆盖越权与留痕断言。
- [ ] 证据文件已归档，BLOCKED 项如实标注。
- [ ] 提交信息前缀正确，工作区无多余生成物。

## 11. 补充协作与验证规则

### 11.1 事实、假设与外部依赖

- 区分已验证事实、产品决策、当前假设和待验证事项；不得把方案示例、接口假设或默认参数表述为已验证结论。
- 伯俊 Bos 的签名、字段、分页、权限、限流、版本差异和性能，以项目接口材料及实测为准。
- DSH 的能力、版本、许可证、工具隔离和运行行为，以锁定版本、官方资料及实测为准；不凭记忆编造 API。
- 实现依赖外部系统或框架前，先检查仓库代码、依赖锁文件、官方文档和阶段计划。关键不确定事项应记录验证方式、结果和影响。

### 11.2 任务执行与沟通

- 开始任务前检查仓库结构、相关代码、配置、现有文档及工作区改动；遵循当前阶段计划，不自行扩大范围。
- 面向非技术产品负责人，用简明中文说明计划、重要取舍、风险和需确认事项；先解释必要术语。
- 需求不完整时，先完成不依赖缺失信息的工作；仅在缺失信息影响数据正确性、安全边界或关键架构决策时提问。
- 小步修改，保持范围聚焦；不覆盖或删除用户已有改动，不做无关重构。
- 未经明确要求，不发布、部署、迁移真实数据、购买服务、联系第三方或使用真实客户数据。
- 按当前阶段验收条件停止；到达人工评审或签字门禁时，汇报并等待，不自动进入下一阶段。

### 11.3 测试、证据与状态

- 按当前阶段计划执行验证要求；每个任务先写失败测试、再实现的约定，以阶段计划明确要求为准。
- 验证状态只能如实标为 `PASS`、`FAIL` 或 `BLOCKED`。外部依赖缺失时记录命令和原始错误，不得写成通过。
- 替代验证必须注明未验证部分；Mock、单元测试或截图不得冒充真实 ERP 流程、RLS 或客户验收。
- 按阶段计划保存验证证据，证据须脱敏，不得含密钥、密码、完整连接串或真实客户敏感数据。
- 未执行的检查明确写“未运行”；不得声称未运行的测试、构建或安全检查已通过。

### 11.4 数据与安全补充

- 模型输出一律视为不可信输入；不得直接执行模型生成的 SQL、URL、文件路径、HTML 或 ERP 请求。
- 数字、排序、汇总和百分比由可复核的确定性程序计算，模型不得推算、补齐或改写业务结果。
- 发生分页中断、超时、部分失败、权限不足或数据不完整时，应明确呈现状态，不得将部分数据标成全量。
- 查询规模、并发、超时和结果大小的护栏数值应通过目标环境验证；在验证前按方案参数视为暂定值。
- 新增 ERP 写入前必须另行完成产品确认、权限与审批设计、重复请求保护、失败补偿、审计和回滚评审；首期保持写能力关闭。
- 所有租户、权限、范围、密钥和审计控制必须由可信服务端强制执行，不能只依赖前端或提示词。

### 11.5 交付说明

每项任务结束时说明：

1. 完成内容及对应需求；
2. 修改文件和重要实现选择；
3. 执行的验证及结果，未运行项和原因；
4. 尚待确认或验证的事项；
5. 对租户隔离、数据范围、敏感数据、ERP 调用和 Agent 工具边界的影响。
