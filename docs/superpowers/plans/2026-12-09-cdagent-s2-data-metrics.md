# CDAgent S2：数据链路、指标与对账执行计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 打通“Mock/真实 Bos → 字典解析 → 受控工具 → 本地汇总 → 指标结果 → 三级对账”的数据链路，并让行数、字节、超时、并发等护栏可测。本阶段不写 Agent、SSE、产物、画布、模板、导出与下钻。

**Architecture:** Spring Boot BFF 内新增 `erp`（Bos 连接器）、`dictionary`（表/字段字典与维度解析）、`mcp`（只读工具注册与调用）、`toolgateway`（策略执行点）、`metric`（指标字典）、`aggregate`（本地汇总）、`reconcile`（三级对账）、`guard`（护栏）八个包；所有数据访问经 `TenantTransaction` 与 RLS；工具调用统一经网关；真实 Bos 未连通时以 WireMock/固定夹具先行，真实环境验证如实记 `BLOCKED`。

**Tech Stack:** Java 21、Spring Boot 3.3、Spring JDBC `JdbcClient`、Flyway、PostgreSQL 16（RLS FORCE）、WireMock 3（契约测试）、JUnit 5、MockMvc、Testcontainers 1.21.4；沿用 S1 的 Vue 3 / DSH 占位，不新增前端页面。

**Spec:** [CDAgent 产品设计方案 v2.0](../../CDAgent-产品设计方案-v2.0.md)（重点第 6、7、10、15.5 章）

**总计划:** [CDAgent v2.0 实施总计划](2026-12-08-cdagent-v2.0-master-plan.md)（§4 S2）

**前序:** [S1 验收报告](../../s1/S1-验收报告.md)（CONDITIONAL GO，已签字）、[S1 执行计划](2026-12-08-cdagent-s1-engineering-base.md)

---

## Global Constraints

- 只做 S2 范围：ERP 只读取数、字典、指标、本地汇总、对账、护栏。**不写** DSH 适配、SSE、Artifact、画布、模板、导出、下钻、分享、异步任务中心。
- 首期只读：不注册 `ObjectCreate` / `ObjectModify` / `ExecuteSQL` 等任何写命令或原生 SQL 工具。
- 所有业务表必须带 `tenant_id`，新表一律 `ENABLE` + `FORCE ROW LEVEL SECURITY`；`tenant_id` 只来自服务端会话。
- 数据范围 = 门店集合 × 品类集合，在取数、汇总、结果返回三处执行；空集合 = 无数据；越权返回 403，不静默缩小。
- 业务数字只能来自工具返回与本地确定性汇总；模型不参与 S2，也不得在测试中硬编码期望值以外的方式“造数”。
- Bos 凭据只从环境变量读取，`app_secret` 加密后入库；日志、证据、异常信息不得出现密钥或完整签名。
- 迁移只通过 Flyway；S1 已使用到 `V4`，本阶段从 `V5` 起编号，禁止改动已应用迁移。
- 每个任务结束提交一次，提交信息用 `s2:` 前缀；证据存 `docs/s2/evidence/`，报告存 `docs/s2/`。
- 命令在仓库根目录、Windows PowerShell 5 下执行；每条新 shell 先注入工具链 PATH：

```powershell
$jdk='C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot'
$mvnHome='C:\Program Files\Apache\apache-maven-3.9.9'
$env:JAVA_HOME=$jdk
$env:Path="$jdk\bin;$mvnHome\bin;C:\Program Files\Git\cmd;$env:Path"
```

## Gate / 状态规则

| 状态 | 含义 | 处理 |
|---|---|---|
| PASS | 测试或证据通过，且可复现 | 可勾选出口项 |
| FAIL | 测试失败或行为不符合设计 | 阻断出口，必须修复 |
| BLOCKED | 外部依赖缺失（Bos 凭据、客户报表、Docker） | 记录命令与原始错误；不得记 PASS |

S2 专用判定：

- 无真实 Bos 凭据时，连接器契约用 WireMock 验证可记 `PASS (mock)`；真实环境探针记 `BLOCKED`，不得声称已连通。
- 无客户 ERP 报表时，L1/L2/L3 对账可先对固定夹具跑通并记 `PASS (fixture)`；客户口径签字记 `BLOCKED`。
- 未执行的检查明确写“未运行”；不得用单元测试替代真实 ERP 或客户对账。

## 0.0 执行状态（2026-12-12）

S2-T1 已实现：新增连接器、凭据加密、SSRF 白名单与 V5 迁移；Mock 契约测试 21 个通过，后端全量 137 个测试通过（Testcontainers 真实 PostgreSQL 16 应用 V1–V7）。2026-12-13 真实探针通过：`ping` 423ms，`M_RETAIL` / `M_RETAILITEM` / `M_RETAILPAYITEM` 单行读取成功，`range=1000` 返回 1000 行、count 正确；确认 form-urlencoded、事务数组、1-based start 与东八区时间戳。401/429 真实行为、限流阈值与性能上限未实测。2026-12-13 更正：Bos 只有 `transactions` 一种信封，代码中 `v2` 裸数组分支属遗留，应移除。

S2-T2 已实现：字典版本化、表/字段导入、维度解析与审计；真实字典在独立 PostgreSQL 16 中验证性导入 2105 表 / 61368 字段；5 张详情页 500 的表已经客户确认在 ERP 停用，按停用表忽略。商品解析因无商品主数据记 `BLOCKED`。

S2-T3 已实现：`tools.json` 单源清单、9 个只读工具、Schema 校验与分派、`GET /api/mcp/tools`；后端全量 97 个测试通过（1 个真实字典测试按环境跳过）。

S2-T4 已实现：`POST /api/tools/{tool}` 唯一入口、角色白名单、参数与字典字段校验、服务端范围注入、空范围短路、字段脱敏与 `tool.call` 审计；后端全量 112 个测试通过。真实 Bos 执行与限额实现仍待联调/T8。

S2-T5 已实现：`metric_definition` 版本化指标字典、8 个暂定口径、按编码/名称/别名解析、多版本显式选择、历史快照只追加；后端全量 119 个测试通过。口径 `owner=待定`、`reconciliation=未对账`，待客户签字。

S2-T6 已实现：`aggregate/` 固定流水线（规范化 → 日期/范围二次过滤 → 口径过滤 → 门店×品类分组 → 5 个零售侧指标计算 → 合计校验）；空范围不请求来源，异常行不推算补全；20 万行夹具汇总 2.8s（`-Xmx512m` 复跑 1.7s / 堆增量约 206MB）；后端全量 125 个测试通过。真实 Bos 明细汇总因范围过滤与品类关联未联调记 `BLOCKED`；库存类口径待库存快照表确认，未纳入本任务。

S2-T7 已实现：`reconcile/` 三级对账（L1 总量、L2 门店×品类×日期、L3 单据抽样），平台值统一经 `AggregationEngine` 重算；夹具 3 个指标（零售数量、零售金额、吊牌金额）全通过（L1 3 项 / L2 15 项 / L3 15 项），注入 1 行金额差异后 L1 失败并在 L2、L3 定位到 `A02/C02/2026-12-04` 与单据 `R005`；报告输出 JSON + Markdown，差异含基准值、平台值、差额与待填说明。后端全量 127 个测试通过。真实客户 ERP 报表未提供，报告与证据明确标注 `BLOCKED: customer baseline missing`。

S2-T8 已实现：`guard/` 单实例护栏——单页 100 行、单查询 20 万行 / 100MB、工具 60s、单轮 10m、租户并发 10、用户并发 2；超行数/字节返回截断标记与原因，并发超限返回 429 + `Retry-After`，超时抛可转异步异常；`ToolGateway`、`BosConnector`、`AggregationEngine` 已接入，部分失败保留已取行且原因必填。定向 11 个测试与后端全量 137 个测试通过。分布式限流、异步任务中心与轮次级超时执行属 S5，本阶段只保留配置并如实标注。

S2-T9 已完成：最终回归全部通过（后端 137 / 前端 7 + 构建 / DSH 2 / Compose `ok`）；三级对账补齐第 3 个指标（吊牌金额），夹具 L1 3 项 / L2 15 项 / L3 15 项一致。验收报告与签字页已发布，结论 `CONDITIONAL GO`；真实 Bos、客户对账、库存类指标、分布式限流与异步执行列为 BLOCKED/条件，等待产品与技术负责人签字，不自动进入 S3。

2026-12-14 真实联调补充：`BosQueryExpression` 改为真实嵌套 `params` 表达式；明细取数改用真实 `M_RETAILITEM` 列 `M_RETAIL_ID;C_STORE_ID`、`M_PRODUCT_ID;M_DIM1_ID`、`M_RETAIL_ID;BILLDATE`、`M_RETAIL_ID;RETAILBILLTYPE`；`RowNormalizer` 支持 ColumnLink 后缀、中文单据类型（正常零售/零售退货）与 `是/否` 有效位；日期范围以 `yyyyMMdd~yyyyMMdd` 下推。环境变量门控的真实测试 `BosLiveIntegrationTest` 5 项通过：`ping` 551ms，`M_RETAIL` 总数 549800 / 门店 318 为 24403，`erp.query` 返回门店与品类过滤后的行，500 行真实明细汇总纳入 495 行且合计与独立重算一致。完整网关 `ToolGatewayLiveBosTest` 3 项通过：HTTP 会话 → 数据库字典 → 凭据解密 → 真实 Bos，`erp.ping`/`erp.query` 均 200，越权品类 403 且审计留痕；期间修复限额线程丢失 `TenantContext` 导致的 502。后端全量 166 项、0 失败；含真实 Bos 时仅 1 跳过（165 通过），无 Bos 时 9 跳过。

---

## 0. 开工前待确认的决定

| # | 决定 | 默认值（未拍板按此执行） | 影响 |
|---|---|---|---|
| D-S2-1 | 真实 Bos 测试环境与最小权限账号 | 立即向客户索取；未到位则全程 Mock-first，G1 保持 BLOCKED | T1/T3/T7 |
| D-S2-2 | 首期 8 个指标口径与 owner | 按设计 7.4 的建议口径，版本 `2026.12-provisional`，owner 标“待定”；客户确认后升版 | T5/T6/T7 |
| D-S2-3 | 表/字段字典来源 | 优先 `resthome.jsp` 导出；否则实施配置 JSON + 抽样验证 | T2 |
| D-S2-4 | MCP 传输形态 | S2 只实现工具注册表、Schema 与调用服务；MCP 传输绑定 DSH 放 S3，避免无消费者的空转 | T3 |
| D-S2-5 | ERP 密钥加密 | AES-GCM，密钥来自 `CDAGENT_ERP_SECRET_KEY`（≥32 字符），启动时校验；轮换放 S5 | T1 |
| D-S2-6 | 对账基准 | 先用仓库内固定夹具跑通三级对账；客户 ERP 报表到位后补真实对账 | T7 |
| D-S2-7 | CI 首跑（S1 遗留） | 推送 `feat/s1-base` 并记录 Actions 结果；S2 出口前必须解除 | 出口 |

## 1. 任务总览

| ID | 任务 | 依赖 | 主要产出 | 证据 | 状态 |
|---|---|---|---|---|---|
| S2-T1 | Bos 连接器（签名/信封/分页/超时/重试/错误归一/限流/凭据加密/SSRF 白名单） | S1 | `erp/`、`V5__erp_connection.sql` | `t1-*.txt` | PASS（Mock 契约 + 真实探针；401/429 与性能未实测） |
| S2-T2 | 表/字段字典导入、版本化、维度解析 | T1 | `dictionary/`、`V6__dictionary.sql` | `t2-*.txt` | PASS（真实字典 2105 表 / 61368 字段；5 张停用表按客户确认忽略；商品解析 BLOCKED） |
| S2-T3 | MCP 只读工具注册表与工具集 | T1 | `mcp/`、`resources/mcp/tools.json` | `t3-*.txt` | PASS（9 个只读工具；真实 `erp.query` 处理链已联调，数据库完整链路 BLOCKED） |
| S2-T4 | 工具网关（身份/角色/白名单/参数/范围注入/限额/脱敏/审计） | T1、T3、S1-T5 | `toolgateway/` | `t4-*.txt` | PASS（限额接口已接，实现留 T8；完整 HTTP 网关 + 数据库字典 + 凭据解密 + 审计已真实联调） |
| S2-T5 | 指标字典 + 版本 + 8 个核心指标 | S1 | `metric/`、`V7__metrics.sql` | `t5-*.txt` | PASS（8 个暂定口径；owner 待定、未对账） |
| S2-T6 | 本地汇总引擎（规范化/范围过滤/口径过滤/分组/校验） | T4、T5 | `aggregate/` | `t6-*.txt` | PASS（夹具与 20 万行基准；真实 Bos 500 行取样汇总已联调，全量分页 BLOCKED） |
| S2-T7 | 三级对账 + 对账报告 | T6 | `reconcile/` | `t7-*.txt`、对账报告 | PASS（夹具 L1/L2/L3；真实客户基准 BLOCKED） |
| S2-T8 | 护栏（行数/字节/超时/并发/部分成功标记） | T4、T6 | `guard/`、配置项 | `t8-*.txt` | PASS（单实例内存限流；分布式限流与异步执行 S5） |
| S2-T9 | 出口验收与签字 | T1–T8 | `S2-验收报告.md`、签字页 | `final-*.txt`、验收报告 | CONDITIONAL GO（报告已发布，待签字） |

---

## Task 1: Bos 连接器（S2-T1）

**Files:**
- Create: `backend/src/main/java/com/cdagent/erp/bos/BosSigner.java`
- Create: `backend/src/main/java/com/cdagent/erp/bos/BosEnvelope.java`
- Create: `backend/src/main/java/com/cdagent/erp/bos/BosConnector.java`
- Create: `backend/src/main/java/com/cdagent/erp/bos/BosErrorMapper.java`
- Create: `backend/src/main/java/com/cdagent/erp/bos/BosRateLimiter.java`
- Create: `backend/src/main/java/com/cdagent/erp/SecretCipher.java`
- Create: `backend/src/main/java/com/cdagent/erp/ErpConnectionRepository.java`
- Create: `backend/src/main/java/com/cdagent/erp/ErpProbeMain.java`
- Create: `backend/src/main/resources/db/migration/V5__erp_connection.sql`
- Modify: `backend/src/main/java/com/cdagent/config/AppProperties.java`（新增 `Erp(secretKey)`）
- Modify: `backend/src/main/java/com/cdagent/config/AppPropertiesValidator.java`
- Modify: `backend/src/test/java/com/cdagent/config/AppPropertiesValidatorTest.java`
- Modify: `backend/src/main/resources/application.yml`
- Modify: `infra/.env.example`
- Test: `backend/src/test/java/com/cdagent/erp/bos/BosSignerTest.java`
- Test: `backend/src/test/java/com/cdagent/erp/bos/BosEnvelopeTest.java`
- Test: `backend/src/test/java/com/cdagent/erp/bos/BosConnectorTest.java`
- Test: `backend/src/test/java/com/cdagent/erp/SecretCipherTest.java`

**Interfaces:**
- `BosSigner.sign(appkey, timestamp, appSecret)` → 32 位小写 MD5；`timestamp(Instant)` → `yyyy-MM-dd HH:mm:ss.SSS`（Asia/Shanghai）。
- `BosEnvelope.v08(command, params)` → 统一请求体：顶层 `transactions` 数组，元素为 `{id, command, params}`。所有 Bos 接口只有这一种信封，**不存在裸数组**（2026-12-13 客户确认）。
- `BosConnector.query(BosQuery)` → 分页拉全后的 `BosPageResult`；`ping()` → 连通性、时延、版本（若返回）。
- `BosConnector` 统一异常：`BosAuthException`（不重试）、`BosTimeoutException`（有限重试）、`BosRateLimitedException`（退避）、`BosProtocolException`（归一错误码）。
- `SecretCipher.encrypt/decrypt`：AES-GCM；密文含 IV 与版本前缀，可直接存 `secret_ciphertext`。
- `ErpConnectionRepository` 只读写 `erp_connection`；查询/写入必须经 `TenantTransaction`；返回给前端的对象永不包含密文。
- `ErpProbeMain`：读取环境变量 `BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET/BOS_ENVELOPE`，缺一即输出 `BLOCKED` 并以非 0 退出。

- [ ] **Step 1: 写失败的签名、信封、加密测试**

```java
class BosSignerTest {
    @Test
    void signsAppkeyTimestampSecretWithMd5() {
        assertEquals("expected-md5", BosSigner.sign("demo-appkey", "2026-12-08 10:00:00.000", "secret"));
    }
}
```

`BosEnvelopeTest` 断言顶层为 `transactions` 包装、且 transaction 含 `id/command/params`；`SecretCipherTest` 断言同一明文两次加密结果不同、解密可还原、篡改密文抛异常。

- [ ] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=BosSignerTest,BosEnvelopeTest,SecretCipherTest test
```

Expected: FAIL —— 类不存在。

- [ ] **Step 3: 实现签名、信封、加密与配置校验**

- 签名只做 MD5，不做额外编码；时间戳固定东八区毫秒格式。
- `AppProperties` 增加 `cdagent.erp.secret-key`，映射 `CDAGENT_ERP_SECRET_KEY`；校验器新增“必填且 ≥32 字符”，并同步修改构造入参的既有测试。
- `application.yml` 与 `infra/.env.example` 同步新增 `CDAGENT_ERP_SECRET_KEY`。
- 加密密钥不落库、不进日志；密文列保持 `bytea`。

- [ ] **Step 4: 写失败的连接器契约测试（WireMock）**

在 `pom.xml` 增加 `org.wiremock:wiremock-standalone:3.9.1`（test scope），覆盖：
- 3 页分页（每页 100）按 `range` 拉全，返回总行数与页数。
- 401/签名错误不重试；500 与超时按配置重试有限次后抛归一异常。
- 响应缺少必要字段时抛 `BosProtocolException`，错误信息不含密钥。
- 限流：超过 `rate_limit_per_minute` 时进入退避或抛 `BosRateLimitedException`（测试用低阈值）。

- [ ] **Step 5: 实现连接器与 `V5` 迁移**

`V5__erp_connection.sql` 为 `erp_connection` 增列：

```sql
alter table erp_connection
  add column envelope text not null default 'v08',
  add column client_id text,
  add column org_id text,
  add column page_size integer not null default 100,
  add column timeout_ms integer not null default 60000,
  add column rate_limit_per_minute integer not null default 60,
  add column table_dict_version text,
  add column secret_updated_at timestamptz;
```

保持 RLS 不变（S1 已对 `erp_connection` 启用 FORCE）；应用账号仅 `select/insert/update`，禁止 `delete`。SSRF 白名单从配置读取（`cdagent.erp.allowed-hosts`），未命中直接拒绝，不发请求。

- [ ] **Step 6: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=BosSignerTest,BosEnvelopeTest,SecretCipherTest,BosConnectorTest,AppPropertiesValidatorTest test
```

Expected: 全部通过；证据写入 `docs/s2/evidence/t1-bos.txt`。

- [ ] **Step 7: 真实环境探针（可为 BLOCKED）**

```powershell
mvn -q -f backend/pom.xml compile
mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.erp.ErpProbeMain" exec:java 2>&1 | Tee-Object docs/s2/evidence/t1-bos-probe.txt
```

Expected: 有凭据时记录 `ping` 成功、首查时延、分页上限；无凭据时明确 `BLOCKED: missing BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET`。

- [ ] **Step 8: 提交**

```powershell
git add backend infra docs/s2/evidence
git commit -m "s2: add bos connector with secret cipher and guardrails"
```

---

## Task 2: 表/字段字典与维度解析（S2-T2）

**Files:**
- Create: `backend/src/main/resources/db/migration/V6__dictionary.sql`
- Create: `backend/src/main/java/com/cdagent/dictionary/TableDictionary.java`
- Create: `backend/src/main/java/com/cdagent/dictionary/FieldDictionary.java`
- Create: `backend/src/main/java/com/cdagent/dictionary/DictionaryRepository.java`
- Create: `backend/src/main/java/com/cdagent/dictionary/DictionaryService.java`
- Create: `backend/src/main/java/com/cdagent/dictionary/DimensionResolver.java`
- Create: `backend/src/main/java/com/cdagent/dictionary/DictionaryImportMain.java`
- Create: `backend/src/main/resources/dictionary/trial-a.json`
- Test: `backend/src/test/java/com/cdagent/dictionary/DictionaryImportTest.java`
- Test: `backend/src/test/java/com/cdagent/dictionary/DimensionResolverTest.java`

**Interfaces:**
- `DictionaryService.importVersion(tenantId, DictionaryBundle)`：写入新版本并置为 active；旧版本保留可回滚。
- `DictionaryService.activate(tenantId, version)`：回滚到指定版本，写审计 `dictionary.activated`。
- `DictionaryService.fields(tenantId, tableCode)` → 字段白名单；未登记字段一律拒绝。
- `DimensionResolver.resolveStore(tenantId, keyword)` / `resolveCategory` / `resolveProduct` → 编码集合；解析结果必须再经 `ScopeGuard` 过滤。
- 字典版本写入 `dictionary_version`；`erp_connection.table_dict_version` 引用当前版本。

**业务口径补充（来自 BOS 3.1 参考资料，仅用于解释与字典整理，不改变 Bos REST 运行时）**

- 元数据层级为 `AD_TABLE → AD_COLUMN`；逻辑表名 `NAME` 与物理表 `REALTABLE_ID` 可能不同。字典必须同时登记“Bos 逻辑表名/ID/快捷码”和“物理表名/列名”，不能把底层物理表名直接当 Bos `Query` 的表名。
- 字段类型：`DATENUMBER` 为 `YYYYMMDD` 数字日期，`DATETIME` 为日期类型；金额/数量精度以物理列与口径精度双重校验。字段级 `MASK`、枚举组、外键 `REF_COLUMN_ID` 可用于生成可读标签与白名单。
- 零售最小字典集：单头 `M_RETAIL`、商品行 `M_RETAILITEM`、支付行 `M_RETAILPAYITEM`。关键字段包括 `BILLDATE`、`C_STORE_ID`、`STATUS`、`RETAILBILLTYPE`、`TOT_AMT_LIST`、`TOT_AMT_ACTUAL`、`TOT_AMT_ACC`、`TYPE`、`QTY`、`PRICELIST`、`PRICEACTUAL`、`PAYAMOUNT`、`C_PAYWAY_ID`、`C_CURRENCY_ID`。
- 品类不在 `V_RETAIL` 中，需经商品行关联商品/品类对象；字典应登记该关联路径，供 T6 真实汇总使用。
- 库存字典：`FA_STORAGE`（当前结存）、`FA_STORAGE_FTP`（`QTYCHANGE`、`CHANGEDATE` 库存流水）、`FA_MONTHSTORE`（`QTYEND` 月结快照）、`C_PERIOD`（月结期间）；库存类指标不能只靠零售明细推导。
- 敏感字段：支付行银行卡号、支付标识，以及成本/毛利字段，必须在字段字典标记 `is_sensitive` / `is_cost`，供 T4 脱敏。
- 以上为业务口径参考，不代表当前客户已启用全部表或字段；真实可用性仍以 T1/T2 联调与字典导入结果为准。

- [x] **Step 1: 写失败的字典导入与版本回滚测试**

断言：导入 v1 后 `fields("零售明细")` 返回登记字段；导入 v2 后 v1 仍可查；`activate(v1)` 后当前版本回到 v1；未登记字段查询抛 `UnknownFieldException`；租户 B 查不到租户 A 的字典（RLS）。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=DictionaryImportTest,DimensionResolverTest test
```

- [x] **Step 3: 写 `V6` 迁移与导入实现**

表：`dictionary_version`、`table_dictionary`、`field_dictionary`，均带 `tenant_id`，启用 ENABLE + FORCE RLS；应用账号对版本表允许 `select/insert/update`（切换 active），对表/字段字典只 `select/insert`，禁止删除与覆盖历史版本。字段字典必须标记 `is_sensitive`、`is_cost`，供 T4 脱敏使用。

- [x] **Step 4: 实现维度解析**

门店/品类解析优先查平台主数据；商品解析先用字典中的示例映射（S2 无商品主数据表，真实解析在客户环境补齐并记 `BLOCKED`）。解析结果必须调用 `ScopeGuard.requireWithin`，超出即 403。

- [x] **Step 5: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=DictionaryImportTest,DimensionResolverTest test
```

证据：`docs/s2/evidence/t2-dictionary.txt`、`t2-rls.txt`。

- [x] **Step 6: 提交**

```powershell
git add backend docs/s2/evidence
git commit -m "s2: add table field dictionary and dimension resolver"
```

---

## Task 3: MCP 只读工具注册表与工具集（S2-T3）

**Files:**
- Create: `backend/src/main/java/com/cdagent/mcp/ToolDefinition.java`
- Create: `backend/src/main/java/com/cdagent/mcp/ToolRegistry.java`
- Create: `backend/src/main/java/com/cdagent/mcp/ErpTools.java`
- Create: `backend/src/main/java/com/cdagent/mcp/McpManifestController.java`
- Create: `backend/src/main/resources/mcp/tools.json`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ToolContext.java`（先固化字段，T4 负责只从会话构造）
- Modify: `backend/src/main/java/com/cdagent/erp/bos/BosConnector.java`（新增 `queryPage` / `count`，供单页读取与计数）
- Modify: `backend/src/main/java/com/cdagent/dictionary/DictionaryService.java`、`DictionaryRepository.java`（表清单查询）
- Test: `backend/src/test/java/com/cdagent/mcp/ToolRegistryTest.java`
- Test: `backend/src/test/java/com/cdagent/mcp/McpManifestTest.java`

**Interfaces:**
- `ToolRegistry.list()` → 9 个只读工具：`erp.ping`、`erp.meta.tables`、`erp.meta.fields`、`erp.query`、`erp.getObject`、`erp.count`、`erp.resolveStore`、`erp.resolveCategory`、`erp.resolveProduct`。
- `GET /api/mcp/tools`（需登录）返回 `name/description/input_schema`，与设计 6.2 一致；不返回内部实现或凭据。
- `ToolRegistry.invoke(name, args, ToolContext)` 只做参数 Schema 校验与分派，权限/范围/限额由 T4 网关执行。
- 明确不注册：`ObjectCreate`、`ObjectModify`、`ObjectDelete`、`ObjectSubmit`、`ExecuteAudit`、`ExecuteSQL`、`ExecuteWebAction`、`SendSMS`、`Import`、`ExecuteBatch`。

- [x] **Step 1: 写失败的工具清单测试**

断言：清单恰好 9 个；`erp.query` 的 `required` 为 `table, columns`；`page_size.maximum=500`；不存在任何写命令或 `ExecuteSQL`；未注册工具调用抛 `UnknownToolException`。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=ToolRegistryTest,McpManifestTest test
```

- [x] **Step 3: 实现注册表与清单接口**

`tools.json` 作为唯一清单源，`ToolRegistry` 启动时加载并校验：工具名唯一、必须声明 `input_schema`、禁止出现写命令关键字。`McpManifestController` 只读返回；S3 的 DSH 传输适配直接消费该清单（D-S2-4）。

- [x] **Step 4: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=ToolRegistryTest,McpManifestTest test
```

证据：`docs/s2/evidence/t3-tools.txt`；安全评审结论写入 `t3-tool-security-review.md`（无写命令、无 `ExecuteSQL`）。

- [x] **Step 5: 提交**

```powershell
git add backend docs/s2/evidence
git commit -m "s2: add read-only mcp tool registry"
```

---

## Task 4: 工具网关（S2-T4）

**Files:**
- Create: `backend/src/main/java/com/cdagent/toolgateway/ToolContext.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ToolGateway.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ToolPolicy.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ParameterValidator.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ScopeInjector.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/FieldMasker.java`
- Create: `backend/src/main/java/com/cdagent/toolgateway/ToolController.java`
- Create: `backend/src/main/java/com/cdagent/guard/QueryLimits.java`（T4 先定接口，T8 实现与压测）
- Modify: `backend/src/main/java/com/cdagent/mcp/ToolRegistry.java`（拆分 validate / execute）
- Modify: `backend/src/main/java/com/cdagent/mcp/ErpTools.java`（过滤条件支持服务端注入的范围列表；getObject 合并范围条件）
- Test: `backend/src/test/java/com/cdagent/toolgateway/ToolGatewayTest.java`
- Test: `backend/src/test/java/com/cdagent/toolgateway/FieldMaskerTest.java`

**Interfaces:**
- `ToolGateway.invoke(ToolContext, toolName, args)` 固定九步：身份 → 角色 → 白名单 → 参数 Schema/字段白名单 → 范围注入 → 限额 → 执行 → 脱敏与截断标记 → 审计。
- `ToolContext` 只从会话构造（tenantId、userId、roles、scope、traceId）；不接受请求体中的租户或范围声明。
- `POST /api/tools/{tool}`：需登录；模型/前端传入的 `tenantId`、`stores`、`categories` 一律忽略；越权 403；未注册 404；参数非法 400；超限 429。
- 审计事件 `tool.call`：`tool_call_id`、`args_summary`（脱敏）、`scope`、`rows`、`duration_ms`、`status`、`trace_id`；字段符合设计 15.5。

- [x] **Step 1: 写五类拒绝测试**

断言：
1. 绕过网关直接调用工具服务不可达（工具服务包内可见性 + 仅控制器经网关）。
2. 店长请求范围外门店 → 403 且写 `security.scope_violation`。
3. 查询未登记字段 → 400，不转发 Bos。
4. 超过行数/并发限额 → 429 或截断标记。
5. 店长请求成本字段 → 返回中该字段被移除（`FieldMasker`），管理员且 `is_cost_authorized` 才可见。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=ToolGatewayTest,FieldMaskerTest test
```

- [x] **Step 3: 实现网关与审计**

- 参数校验以 `tools.json` 的 `input_schema` 为准；字段白名单来自 T2 字典。
- 范围注入：把 `ScopeContext` 的门店/品类编码转成结构化过滤条件，禁止模型覆盖。
- 范围短路：门店或品类任一为空即返回 `status=empty_scope`，不调用 Bos；数据表无法同时表达门店与品类时拒绝（`scope_not_enforceable`），不静默缩小后继续。
- 门店/品类列名暂以 `C_STORE_ID`、`C_CATEGORY_ID` 等候选约定匹配字典字段，真实 Bos 联调前视为暂定值。
- 限额调用 T8 的 `QueryLimits`；S2-T4 先接接口，未注册实现时不施加限额，该缺口如实写入证据。
- 审计复用 S1 `AuditWriter`，不新增表；失败也要写 `tool.call`（`status=error`）；`args_summary` 只留表名、列数、过滤字段名与分页，不记录取值。

- [x] **Step 4: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=ToolGatewayTest,FieldMaskerTest test
```

证据：`docs/s2/evidence/t4-gateway.txt`、`t4-audit.txt`。

- [x] **Step 5: 提交**

```powershell
git add backend docs/s2/evidence
git commit -m "s2: add tool gateway policy enforcement and audit"
```

---

## Task 5: 指标字典与 8 个核心指标（S2-T5）

**Files:**
- Create: `backend/src/main/resources/db/migration/V7__metrics.sql`
- Create: `backend/src/main/java/com/cdagent/metric/MetricDefinition.java`
- Create: `backend/src/main/java/com/cdagent/metric/MetricRegistry.java`
- Create: `backend/src/main/java/com/cdagent/metric/MetricRepository.java`
- Create: `backend/src/main/java/com/cdagent/metric/MetricUndefinedException.java`
- Create: `backend/src/main/java/com/cdagent/metric/MetricAmbiguousException.java`
- Create: `docs/s2/metrics-provisional.md`
- Test: `backend/src/test/java/com/cdagent/metric/MetricRegistryTest.java`
- Modify: `backend/src/test/java/com/cdagent/db/RlsCatalogTest.java`（新增 `metric_definition`）

**Interfaces:**
- `MetricRegistry.resolve(tenantId, nameOrAlias, version?)`：返回唯一口径；同名多版本/多口径时抛 `MetricAmbiguousException`，要求调用方显式选择，禁止默认取一个。
- 未登记指标抛 `MetricUndefinedException`，错误信息固定“口径未定义”，不得猜测。
- 8 个指标：零售数量、零售金额、吊牌金额、折扣率、客单价、期末库存数量、库存金额、售罄率；版本 `2026.12-provisional`，owner 暂为“待定”，`reconciliation=未对账`。

- [x] **Step 1: 写失败的指标注册与歧义测试**

断言：8 个指标可解析；未登记指标被拒；同一指标存在 v1/v2 时 `resolve` 抛歧义异常；已生成结果引用旧版本时口径不随新版本变化。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=MetricRegistryTest test
```

- [x] **Step 3: 写 `V7` 迁移与种子**

`metric_definition` 字段：`code/name/aliases/definition/formula/source/grain/filters/exclusions/unit/precision/currency/owner/version/effective_from/reconciliation/notes`；唯一键 `(tenant_id, code, version)`；启用 ENABLE + FORCE RLS；应用账号只 `select/insert`，禁止改历史版本。种子写入租户 A 的 8 个指标（租户 B 不写，避免伪造客户口径）。迁移账号是表 owner，FORCE RLS 同样生效，种子前需 `set_config('app.tenant_id', ...)`。

- [x] **Step 4: 实现注册表并运行**

```powershell
mvn -q -f backend/pom.xml -Dtest=MetricRegistryTest test
```

证据：`docs/s2/evidence/t5-metrics.txt`；口径表另存 `docs/s2/metrics-provisional.md`，标注“待客户 owner 签字”。

- [x] **Step 5: 提交**

```powershell
git add backend docs/s2/evidence docs/s2/metrics-provisional.md
git commit -m "s2: add provisional metric dictionary"
```

---

## Task 6: 本地汇总引擎（S2-T6）

**Files:**
- Create: `backend/src/main/java/com/cdagent/aggregate/AggregationEngine.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/AggregationRequest.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/AggregationResult.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/RowNormalizer.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/MetricCalculator.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/ErpRowSource.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/BosRowSource.java`
- Create: `backend/src/main/java/com/cdagent/aggregate/AggregationMain.java`
- Create: `backend/src/test/resources/aggregate/retail-sample.json`
- Test: `backend/src/test/java/com/cdagent/aggregate/AggregationEngineTest.java`
- Test: `backend/src/test/java/com/cdagent/aggregate/AggregationBenchmarkTest.java`

**Interfaces:**
- 流水线固定：明细行 → 规范化 → 范围二次过滤 → 口径过滤 → 分组 → 指标计算 → 校验（合计 = 明细之和、空值/异常值）→ 输出。
- `AggregationResult` 必须带：维度值、指标值、行数、口径版本、数据时间、范围快照、是否截断、是否部分数据。
- `ErpRowSource` 抽象数据来源：生产用 `BosRowSource`（经 T4 网关）；测试用固定夹具；禁止绕过工具网关直连 Bos。
- `AggregationMain`：固定脚本入口，按夹具数据输出 3 个核心指标的 L1 汇总与耗时。

**业务口径补充（来自 BOS 3.1 参考资料，仅用于解释口径，不改变 Bos REST 运行时）**

- 粒度：单头 `M_RETAIL`、商品行 `M_RETAILITEM`、支付行 `M_RETAILPAYITEM` 三者是一对多关系；商品行与支付行直接 JOIN 会放大金额，必须分表按主键聚合。
- 金额：`TOT_AMT_LIST` 是标价、`TOT_AMT_ACTUAL` 是成交、`TOT_AMT_ACC` 是结算，三者不可混用；零售金额与吊牌金额分别取自对应字段，退货/红冲按实际有符号金额汇总，已为负数的行不得再次取反。
- 状态与类型：样例 `STATUS=2` 为提交，`RETAILBILLTYPE='CMR'` 为正常零售；商品行 `TYPE` 样例 1 正常、2 退货、3 赠品、5 换货。口径过滤必须显式写明，不用单头 `DOCTYPE` 推断退货。
- 日期：`BILLDATE` 是单据日 `YYYYMMDD`；库存变动日看 `DATEOUT`，不能用 `BILLDATE` 代替。日期范围过滤需保持包含首尾的约定，并与真实列类型核对。
- 头行差异：单头成交额与商品行净额可能不一致（缺行、舍入、价格或批次），应作为质量指标单独输出，不得强行抹平。
- 品类：`V_RETAIL` 无品类列，需经商品行关联商品/品类；夹具可直接提供品类码，真实汇总结论仍以客户字段路径为准。
- 库存类指标：期末库存数量、库存金额、售罄率应来自 `FA_STORAGE` + `FA_STORAGE_FTP`，历史期初用 `FA_MONTHSTORE` + `C_PERIOD` 快照；本任务只实现 5 个零售侧指标，库存类保持未实现，待快照表与口径确认后再接入。
- 支付与导购数据独立聚合；支付行银行卡号、支付标识等敏感列不得进入汇总结果或证据。

- [x] **Step 1: 写失败的口径与合计测试**

断言：
- 合计 = 明细逐行之和（金额、数量精确到约定小数位）。
- 退货行按指标口径扣除；无效状态行被排除。
- 空范围返回 0 行，不返回全量。
- 分组维度（门店 × 品类）每组数值与手工样例零差异。
- 范围外的明细即使出现在源数据中也被二次过滤。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=AggregationEngineTest test
```

- [x] **Step 3: 实现汇总与基准测试**

内存流式聚合；20 万行基准测试用固定夹具生成，断言 ≤30s 并记录实际耗时、峰值内存（可用 `-Xmx512m` 复跑）。超 20 万行走 T8 的截断/异步标记，不在本任务实现异步执行。

- [x] **Step 4: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=AggregationEngineTest,AggregationBenchmarkTest test 2>&1 | Tee-Object docs/s2/evidence/t6-aggregate.txt
```

- [x] **Step 5: 提交**

```powershell
git add backend docs/s2/evidence
git commit -m "s2: add local aggregation engine with benchmark"
```

---

## Task 7: 三级对账（S2-T7）

**Files:**
- Create: `backend/src/main/java/com/cdagent/reconcile/Reconciler.java`
- Create: `backend/src/main/java/com/cdagent/reconcile/ReconciliationReport.java`
- Create: `backend/src/main/java/com/cdagent/reconcile/ReconcileMain.java`
- Create: `backend/src/test/resources/reconcile/baseline-l1.json`
- Create: `backend/src/test/resources/reconcile/baseline-l2.json`
- Create: `backend/src/test/resources/reconcile/baseline-l3.json`
- Test: `backend/src/test/java/com/cdagent/reconcile/ReconcilerTest.java`

**Interfaces:**
- L1：总量金额/数量对比；L2：按门店/品类/日期分组对比，差异定位到组；L3：按 SKU/单据抽样逐行对比。
- `ReconciliationReport`：级别、基准来源、指标版本、通过/差异、差异明细（组/行）、生成时间；输出 JSON + Markdown。
- `ReconcileMain`：读取夹具基准，跑平台汇总，生成 `docs/s2/evidence/t7-reconcile-report.md`。
- 真实客户 ERP 报表未提供时，报告明确标注 `BLOCKED: customer baseline missing`，不得记为通过。

**业务口径补充（来自 BOS 3.1 参考资料，仅用于解释基准口径，不改变 Bos REST 运行时）**

- 基准必须写明：数据来源与抽取时间、状态过滤（如 `STATUS=2`）、零售类型（如 `RETAILBILLTYPE='CMR'`）、日期字段（单据日 `BILLDATE` 或库存日 `DATEOUT`）、金额字段（标价/成交/结算）、符号规则、币种、门店/品类/单据范围、头行口径。
- 金额与数量按实际有符号明细汇总；退货/红冲已为负数的行不得再次取反。头行差异应作为单独质量项呈现，不作为对账失败强行抹平。
- L1 对总量、L2 对门店×品类×日期分组、L3 对单据或 SKU 抽样；当前 L3 按单据号，SKU 粒度待商品主数据与品类关联接入。
- 库存类对账使用 `FA_STORAGE`、`FA_STORAGE_FTP`、`FA_MONTHSTORE`、`C_PERIOD` 的快照与流水，先固定结存截点、SKU/店仓/组织与期初期末规则；没有快照或结存截点不清时记 `BLOCKED`，不得用零补齐。
- 质量标记至少覆盖：头行金额差异、`NO_ROWS`（范围内无交易/无库存）、`LEDGER_UNDATED`（流水无法归属期间）、未知符号/未知支付方式/未知来源类型。质量标记与对账差异分开呈现。
- 客户基准应由客户按其 ERP 报表口径生成，并与平台 REST 取数使用同一状态、日期、金额与范围定义；平台不提供数据库直连核验通道。

- [x] **Step 1: 写失败的对账测试**

断言：完全一致时三级均 PASS；人工向夹具注入 1 行差异后，L1 失败、L2 定位到对应门店/品类组、L3 定位到具体行；差异报告包含基准值、平台值、差额。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=ReconcilerTest test
```

- [x] **Step 3: 实现对账与报告生成**

金额比较按指标精度（默认 2 位）与舍入规则；数量按整数；差异必须可解释字段（口径、过滤、时点、权限、数据延迟）留空待填。报告不写入真实客户敏感数据，只保留脱敏样例。

- [x] **Step 4: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=ReconcilerTest test
mvn -q -f backend/pom.xml compile
mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.reconcile.ReconcileMain" exec:java 2>&1 | Tee-Object docs/s2/evidence/t7-reconcile.txt
```

证据：`t7-reconcile.txt`、`t7-reconcile-report.md`；真实环境对账单独记 `BLOCKED`。

- [x] **Step 5: 提交**

```powershell
git add backend docs/s2/evidence
git commit -m "s2: add three level reconciliation report"
```

---

## Task 8: 护栏（S2-T8）

**Files:**
- Create: `backend/src/main/java/com/cdagent/guard/QueryLimits.java`
- Create: `backend/src/main/java/com/cdagent/guard/QueryGuardProperties.java`
- Create: `backend/src/main/java/com/cdagent/guard/ConcurrencyLimiter.java`
- Create: `backend/src/main/java/com/cdagent/guard/PartialResult.java`
- Test: `backend/src/test/java/com/cdagent/guard/QueryLimitsTest.java`
- Test: `backend/src/test/java/com/cdagent/guard/ConcurrencyLimiterTest.java`
- Modify: `backend/src/main/java/com/cdagent/erp/bos/BosConnector.java`（接入限额）
- Modify: `backend/src/main/java/com/cdagent/aggregate/AggregationEngine.java`（接入字节/行数/部分成功）
- Modify: `backend/src/main/resources/application.yml`、`infra/.env.example`

**Interfaces:**
- 配置项：`cdagent.guard.max-rows=200000`、`max-bytes=104857600`、`tool-timeout=60s`、`turn-timeout=10m`、`tenant-concurrency=10`、`user-concurrency=2`、`page-size=100`。
- 超行数/字节：返回 `PartialResult`（`truncated=true`、`reason`、`rowsReturned`），不得冒充全量；超时：抛 `ToolTimeoutException` 并标记可转异步（异步执行 S5）。
- 并发：按租户/用户信号量；超限返回 429，附 `Retry-After`。
- 部分失败：分页中途失败时保留已取行，`partial=true`，错误原因必填。

- [x] **Step 1: 写失败的护栏测试**

断言：20 万 + 1 行触发截断标记；超过字节上限触发截断；模拟超时抛超时异常；租户第 11 个并发、用户第 3 个并发返回 429；分页第 2 页失败时结果 `partial=true` 且不标记为成功全量。

- [x] **Step 2: 运行并确认失败**

```powershell
mvn -q -f backend/pom.xml -Dtest=QueryLimitsTest,ConcurrencyLimiterTest test
```

- [x] **Step 3: 实现护栏并接入链路**

测试使用小阈值覆盖（例如 `max-rows=10`）以便快速复现；生产默认值保持设计 10.2。并发限流为单实例内存实现，多实例分布式限流记入 S5，不在本阶段假装已实现。

- [x] **Step 4: 运行并确认通过**

```powershell
mvn -q -f backend/pom.xml -Dtest=QueryLimitsTest,ConcurrencyLimiterTest test
mvn -q -f backend/pom.xml -Dtest=AggregationBenchmarkTest test
```

证据：`docs/s2/evidence/t8-guard.txt`。

- [x] **Step 5: 提交**

```powershell
git add backend infra docs/s2/evidence
git commit -m "s2: enforce query guardrails and partial result marking"
```

---

## Task 9: S2 出口验收与签字（S2-T9）

**Files:**
- Create: `docs/s2/S2-验收报告.md`
- Create: `docs/s2/S2-签字页.md`
- Create: `docs/s2/evidence/index.md`

**Interfaces:**
- Consumes: T1–T8 全部证据。
- Produces: 可评审的验收报告、证据索引、签字页；每条结论附命令与证据路径。

- [x] **Step 1: 全量回归**

```powershell
mvn -B -f backend/pom.xml verify 2>&1 | Tee-Object docs/s2/evidence/final-backend.txt
npm --prefix frontend test 2>&1 | Tee-Object docs/s2/evidence/final-frontend.txt
npm --prefix frontend run build 2>&1 | Tee-Object docs/s2/evidence/final-build.txt
npm --prefix dsh test 2>&1 | Tee-Object docs/s2/evidence/final-dsh.txt
npm --prefix infra run validate 2>&1 | Tee-Object docs/s2/evidence/final-compose.txt
```

Expected: 全部通过；Docker/Testcontainers 项按实际结果记 PASS 或 BLOCKED。

- [x] **Step 2: 生成证据索引**

列：编号、结论、命令、证据文件、备注（Mock/真实、夹具/客户）。

- [x] **Step 3: 写验收报告**

必含：环境与版本；S2-T1～T8 逐项结论；出口检查表；BLOCKED 清单（真实 Bos、客户对账、CI 首跑若仍未解除）；与设计的偏差（MCP 传输延后、并发限流单实例、字典来源）；结论 `GO` / `CONDITIONAL GO` / `NO-GO`。

- [x] **Step 4: 写签字页并停下**

签字页字段与 S1 一致：结论、条件、责任人、日期、范围确认。**写完即停止，等待用户签字，不自动进入 S3。**

- [x] **Step 5: 提交**

```powershell
git add docs/s2
git commit -m "docs: publish s2 acceptance report"
```

---

## 2. S2 出口检查

- [x] 8 个核心指标写入字典并版本化；至少 3 个与基准（夹具或客户报表）L1/L2 一致，L3 抽样一致。
- [x] 20 万行聚合性能已记录，且 ≤30s；超限行为符合设计 10.2（截断/部分标记，不冒充全量）。
- [x] 工具清单经安全评审：无 `ExecuteSQL`、无任何写命令；`erp.query` Schema 与设计 6.2 一致。
- [x] 五类网关拒绝用例全部通过：绕过网关、越权范围、非法参数、超限、敏感字段。
- [x] 超时、字节、行数、并发护栏有测试；部分失败明确标注。
- [x] A1（数字一致）具备对账报告与客户签字入口；真实客户对账如未完成，如实记 `BLOCKED`。
- [x] `mvn -B verify`、前端测试与构建、DSH 测试、Compose 静态校验全绿。
- [ ] S1 遗留的 CI 首跑 BLOCKED 已解除并记录 Actions 结果（或明确写入 S2 条件）。

## 3. S2 不做（防止范围蔓延）

- 不写 `AgentRuntime`、DSH 适配器、SSE、会话消息与三栏工作台。
- 不建 Artifact、画布、模板、导出、下钻、分享。
- 不做异步任务中心、缓存、降级矩阵、告警（S5）。
- 不做真实 ERP 写操作、归因分析、PDF、公网分享。
- 不在未接入范围与审计前接触真实客户数据。

## 4. 风险与应对

| 风险 | 触发信号 | 应对 |
|---|---|---|
| Bos 凭据长期缺失 | G1 持续 BLOCKED | Mock-first 完成链路与测试；真实探针留空并如实标注；不承诺演示日期 |
| Bos 字段/信封与文档不一致 | 契约测试与真实环境结果不同 | 连接器适配层；以实测为准更新字典（信封固定 `transactions`，无裸数组） |
| 指标口径未冻结 | 对账反复差异 | 版本化 + 歧义必须选择 + owner 签字；未登记指标拒绝 |
| 20 万行性能不达标 | 超过 30s 或 OOM | 列裁剪、流式分页、PG 临时表、分片；先保 8 个核心指标 |
| 范围被绕过 | 网关拒绝用例失败 | 范围在取数/汇总/返回三处执行；RLS 兜底；越权即 403 |
| 密钥泄露 | 日志/证据出现 secret | 只从环境变量读取；AES-GCM 存储；日志脱敏；证据复检 |
| 并发限流单实例失效 | 多实例部署后超限 | S5 引入分布式限流；S2 报告中注明限制 |
| CI 首跑未解除 | Actions 无结果 | 推送分支并记录；S2 出口前必须完成 |

## 5. 命令与证据约定

```powershell
# 环境自检
powershell -ExecutionPolicy Bypass -File infra/scripts/check-env.ps1

# 后端单测/全量
mvn -q -f backend/pom.xml -Dtest=<TestClass> test
mvn -B -f backend/pom.xml verify

# 前端/DSH/Compose 静态校验
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix dsh test
npm --prefix infra run validate
```

- 证据文件命名：`docs/s2/evidence/<task>-<topic>.txt|md`；截图仅在确有界面时使用。
- 所有证据必须脱敏：无密码、无密钥、无完整连接串、无真实客户数据。
- 每个任务完成后更新 `docs/s2/evidence/index.md` 的对应行，结论只能是 `PASS` / `FAIL` / `BLOCKED`。
