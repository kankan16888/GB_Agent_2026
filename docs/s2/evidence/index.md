# S2 证据索引

日期：2026-12-09（T1）/ 2026-12-11（T2）/ 2026-12-13（T9 最终回归）（Asia/Shanghai）
分支：`feat/s1-base`（S2 从 S1 基线继续）

| 编号 | 结论 | 命令 | 证据文件 | 备注 |
|---|---|---|---|---|
| S2-T1 Bos 连接器（Mock 契约） | PASS（mock） | `mvn -q -f backend/pom.xml -Dtest=BosSignerTest,BosEnvelopeTest,SecretCipherTest,BosConnectorTest,AppPropertiesValidatorTest test` | `t1-bos.txt` | 21 个测试通过；分页、401 不重试、500/超时重试、错误归一、限流、密文往返 |
| S2-T1 真实 Bos 探针 | BLOCKED | `mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.erp.ErpProbeMain" exec:java` | `t1-bos-probe.txt` | 缺 `BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET`；未连接真实环境 |
| S2-T1 真实 Bos 探针（2026-12-13） | PASS | 同上 | `t1-bos-live.txt` | 主机端口可达、HTTP 200；`ping` 423ms；`M_RETAIL` / `M_RETAILITEM` / `M_RETAILPAYITEM` 单行读取成功；`range=1000` 返回 1000 行；已确认 form-urlencoded、事务数组、1-based start、东八区时间戳 |
| S2-T1 全量回归（V5 迁移） | PASS | `mvn -B -f backend/pom.xml verify` | 本文件记录 | 64 个测试全部通过；Testcontainers 真实 PostgreSQL 16 上应用 V1–V5 |
| S2-T1 CI | PASS | `gh run watch 48295787077` | 本文件记录 | 提交 `25776d3`；backend/frontend/dsh 三个作业 success |
| S2-T2 字典导入/版本/维度解析 | PASS | `mvn -q -f backend/pom.xml "-Dtest=DictionaryImportTest,DimensionResolverTest" test` | `t2-dictionary.txt` | 13 个测试通过；v1/v2 版本、回滚、未登记字段拒绝、历史只读、审计 |
| S2-T2 字典租户隔离（RLS） | PASS | `mvn -q -f backend/pom.xml "-Dtest=DictionaryImportTest#dictionaryIsIsolatedByTenant" test` | `t2-rls.txt` | 租户 B 看不到租户 A 的版本、表、字段 |
| S2-T2 真实字典导入与核心表核对 | PASS | `mvn -q -f backend/pom.xml "-Dtest=RealDictionaryImportTest" test` | `t2-real-dictionary.txt` | 真实 PostgreSQL 16；2105 表 / 61368 字段 / 5 个详情页失败；核心表字段断言通过 |
| S2-T2 全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t2-backend-full.txt` | 78 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V6 |
| S2-T3 只读工具注册表 | PASS | `mvn -B -f backend/pom.xml "-Dtest=ToolRegistryTest,McpManifestTest" test` | `t3-tools.txt` | 17 个测试通过；恰好 9 个只读工具、`input_schema`、`page_size` 上限 500、未知工具与非法参数拒绝 |
| S2-T3 工具安全评审 | PASS | 清单静态评审 + 启动校验 + 接口测试 | `t3-tool-security-review.md` | 无写命令、无 `ExecuteSQL`、无凭据；过滤条件仅等值且字段/取值受限 |
| S2-T3 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t3-backend-full.txt` | 97 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V6；新增 `queryPage`/`count` 契约用例 |
| S2-T3 CI | PASS | `gh run watch 48821396068` | 本文件记录 | 提交 `470b337`；backend/frontend/dsh 三个作业 success |
| S2-T4 工具网关 | PASS | `mvn -B -f backend/pom.xml "-Dtest=ToolGatewayTest,FieldMaskerTest" test` | `t4-gateway.txt` | 15 个测试通过；401/403/404/400/429、空范围短路、服务端范围注入、不可强制范围拒绝、敏感/成本字段脱敏 |
| S2-T4 审计 | PASS | `mvn -B -f backend/pom.xml "-Dtest=ToolGatewayTest#outOfScopeStoreFilterIsForbiddenAndAudited+auditRecordsToolCallWithoutArgumentValues" test` | `t4-audit.txt` | `tool.call` 与 `security.scope_violation` 留痕；args_summary 不含过滤取值 |
| S2-T4 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t4-backend-full.txt` | 112 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V6 |
| S2-T4 CI | PASS | `gh run watch`（提交 `1c5b4fc`） | 本文件记录 | backend/frontend/dsh 三个作业 success |
| S2-T5 指标字典 | PASS | `mvn -B -f backend/pom.xml "-Dtest=MetricRegistryTest,RlsCatalogTest" test` | `t5-metrics.txt` | 9 个测试通过；8 个暂定口径、别名、未定义、多版本显式选择、历史快照不变、RLS、只追加 |
| S2-T5 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t5-backend-full.txt` | 119 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V7 |
| S2-T5 CI | PASS | `gh run watch`（提交 `996b3e6`） | 本文件记录 | backend/frontend/dsh 三个作业 success |
| S2-T6 本地汇总引擎 | PASS（夹具） | `mvn -B -f backend/pom.xml "-Dtest=AggregationEngineTest,AggregationBenchmarkTest" test` | `t6-aggregate.txt` | 6 个测试通过；口径过滤、退货扣减、无效行排除、空范围无数据、范围外二次过滤、分组零差异；20 万行 2.8s |
| S2-T6 夹具入口 | PASS（夹具） | `mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.aggregate.AggregationMain" exec:java` | `t6-aggregation-main.txt` | 14 行来源、6 行纳入、3 行异常、2 行超范围、1 行超日期、2 行口径外；总分组合计一致 |
| S2-T6 20 万行低内存复跑 | PASS | `mvn -B -f backend/pom.xml "-Dtest=AggregationBenchmarkTest" "-DargLine=-Xmx512m" test` | `t6-benchmark-512m.txt` | 1.7s，堆增量约 206MB；预算 30s |
| S2-T6 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t6-backend-full.txt` | 125 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V7 |
| S2-T6 CI | PASS | `gh run watch 48835064496`（提交 `bf31176`） | 本文件记录 | backend/frontend/dsh 三个作业 success |
| S2-T7 三级对账 | PASS（夹具） | `mvn -q -f backend/pom.xml "-Dtest=ReconcilerTest" test` | `t7-reconcile-test.txt` | 2 个测试通过；夹具 3 个指标 L1 3 项 / L2 15 项 / L3 15 项全通过；注入 1 行金额差异后 L1 失败并定位到 L2 组 `A02/C02/2026-12-04`、L3 单据 `R005` |
| S2-T7 对账报告 | PASS（夹具） | `mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.reconcile.ReconcileMain" exec:java` | `t7-reconcile.txt`、`t7-reconcile-report.md` | JSON + Markdown；报告末尾明确 `BLOCKED: customer baseline missing`，未记为已对账 |
| S2-T7 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t7-backend-full.txt` | 127 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V7 |
| S2-T7 CI | PASS | `gh run watch 48837472435`（提交 `93854bd`） | 本文件记录 | backend/frontend/dsh 三个作业 success |
| S2-T8 护栏定向 | PASS | `mvn -B -f backend/pom.xml "-Dtest=QueryLimitsTest,ConcurrencyLimiterTest,AggregationBenchmarkTest" test` | `t8-guard.txt` | 11 个测试通过；20 万+1 行与字节超限截断、50ms 超时、租户第 11 / 用户第 3 并发拒绝、部分失败原因必填、引擎行数护栏 |
| S2-T8 20 万行基准 | PASS | 同上 | `t8-guard.txt` | 1.8s ≤ 30s；护栏默认阈值下不截断 |
| S2-T8 后端全量回归 | PASS | `mvn -B -f backend/pom.xml verify` | `t8-backend-full.txt` | 137 个测试通过、1 个真实字典测试按环境跳过；应用 V1–V7 |
| S2-T8 未验证边界 | BLOCKED | — | 本文件记录 | 轮次级超时（`turn-timeout`）已配置但 S2 无 Agent 轮次可执行；多实例分布式限流与异步执行属 S5，未实现 |
| S2-T8 CI | PASS | `gh run watch 49068497212`（提交 `e5f088e`） | 本文件记录 | backend/frontend/dsh 三个作业 success |
| S2-T9 后端最终回归 | PASS | `mvn -B -f backend/pom.xml verify` | `final-backend.txt` | 137 个测试通过、1 个真实字典测试按环境跳过；Testcontainers 真实 PostgreSQL 16 应用 V1–V7 |
| S2-T9 前端测试 | PASS | `npm --prefix frontend test` | `final-frontend.txt` | 3 个测试文件、7 个用例通过 |
| S2-T9 前端构建 | PASS | `npm --prefix frontend run build` | `final-build.txt` | 构建成功；主 chunk 约 1.07MB 体积警告，不影响产物 |
| S2-T9 DSH 测试 | PASS | `npm --prefix dsh test` | `final-dsh.txt` | 2 个冒烟用例通过 |
| S2-T9 Compose 静态校验 | PASS | `npm --prefix infra run validate` | `final-compose.txt` | 输出 `compose ok` |
| S2-T9 验收报告与签字页（2026-12-17 更新，已签字） | PASS（验收通过，GB 2026-12-17 签字生效） | 汇总 S2-T9、B1/B2 对账（8/8 指标）与库存在线链路证据 | `../S2-验收报告.md`、`../S2-签字页.md` | 出口检查全部通过/附注；原 BLOCKED 中真实 Bos、客户对账与口径签字、库存 3 指标已解除；非阻断遗留：口径回写字典、生产库存网关取数、BK3、整月售罄率、S5 分布式限流/异步/轮次超时、最新提交远端 CI；签字页待产品与技术负责人签署 |
| S2-B1 基准对账（2026-12-15，两轮，已关闭：零售 5 指标） | PASS（零售 5 指标；库存 3 项仍待 B2） | 真实 Bos 只读复算：`mvn exec:java` 临时探针（用后已删） | `../B1/B1-对账报告.md`、`b1-reconcile-probe.txt` | 第一轮发现吊牌 +127（100% 归因 8 条赠品行，客户报表口径与签字确认单不一致）；owner GB 按方案 B 修正基准报表（L1 吊牌 4933、玩具 -29、日常装备 -12），第二轮复核 L1/L2/L3 全部零差异；L1 折扣率展示值按签字公式修正为 0.65（§9/§10）；维度落实：大类=`M_DIM4`、门店业务编码经 `C_V_RESTORE` 解析；`M_RETAIL` 双条件 AND 过滤超时，单条件日期 47ms 可用 |
| S2-B2 库存字典探测（2026-12-16，7 轮） | PASS（字段结构）/ BLOCKED（成本价列、条码值映射） | 真实 Bos 只读探针（用后已删） | `../B2/B2-字典探测报告.md`、`b2-inventory-probe.txt` | `V_FA_V_STORAGE1` 12 列确认（含 `M_PRODUCTALIAS_ID` 条码维度，重复行之谜解开：4138 行/3290 alias）；`FA_STORAGE_FTP` 确认 `QTYCHANGE` 变动数量 + **`CHANGEDATE` 变动日期（owner 修正：反算按 CHANGEDATE，不用 BILLDATE）**、单日 35 行查询可行；视图仅当前快照（12-16 ΣQTY=10271/ΣAMT=653264 ≠ 12-15 基准）→ 基准复算必须流水反算；BLOCKED：成本价列未定位（流水表无金额变动列）、限流严于 240/min、M_PRODUCTALIAS 不可直查 |
| S2-T9 CI | PASS | `gh run watch 49081396720`（提交 `11b5873`） | 本文件记录 | 首次 `e29c78d` 因 `SchemaSmokeTest` 租户计数顺序依赖失败；改为断言种子租户存在后重跑，backend/frontend/dsh 三作业 success |
| S2-T3 真实 Bos `erp.query` 处理链（2026-12-14） | PASS | `mvn -f backend/pom.xml "-Dtest=BosLiveIntegrationTest" test` | `t3-t4-t6-bos-live.txt` | 环境变量门控；真实返回门店 `318`、品类 `3098` 的行；前 20 行规范化 `invalid=0`；`M_RETAIL` 总数 549800 / 门店 318 为 24403 |
| S2-T4 完整工具网关 + 真实 Bos（2026-12-14） | PASS | `mvn -f backend/pom.xml "-Dtest=ToolGatewayLiveBosTest" test` | `t4-gateway-live.txt` | HTTP 会话 → 数据库字典 → 凭据解密 → 真实 Bos：`erp.ping` 200、`erp.query` 返回 20 行且全部为门店 `318`/品类 `3098`；审计含表名与 `tool_call_id`；越权品类 403 并留痕 3 项通过 |
| S2-T6 真实 Bos 明细汇总 | PASS（500 行取样） | 同上 | `t3-t4-t6-bos-live.txt` | 纳入 495 行、异常 5 行；零售数量 540、金额 31782.00、吊牌 48311.00 与独立重算一致；`has_more=true`，非全量 |
| S2 后端全量回归（2026-12-14） | PASS | 无 Bos：`mvn -B -f backend/pom.xml verify`；含 Bos：`mvn -B -f backend/pom.xml verify` + 真实环境变量 | `t4-gateway-live-backend-full.txt`、`t4-gateway-live-full-suite.txt` | 共 166 项、0 失败；无 Bos 时 9 跳过，含 Bos 时仅 1 跳过（真实字典），真实处理链 5 项、完整网关 3 项与线程上下文回归 1 项均通过；原生 PostgreSQL 16.14 应用 V1–V7 |
| S2-B2 库存指标真实对账（2026-12-16，含金额） | PASS | `mvn -B -f backend/pom.xml "-Dtest=InventoryReconcileLiveTest" test` | `b2-reconcile.txt`、`../B2/B2-对账报告.md` | 快照 4125 行、流水 1421 行（507 行 CHANGEDATE≠BILLDATE）；经销商 72 成本 3184 行（PERCOST 1391 商品 + PRECOST 兜底 352，无缺失）；12-15 数量 L1 9741 vs 9736（+5 全部归因为基准导出后补录的 5 笔销售入库单，剔除后 L1 与 10 大类 L2 零差异）；12-15 金额含补录 227619.18、剔除后 227273.68=基准（逐条码行保留 2 位后汇总，10 大类零差异）；12 月售罄率 6/6 一致；11-30 基准 owner 已确认以平台反算值为准；差异接受 owner 已确认；修复 BosConnector 0 基分页并补 orderby ID |
| S2-B2 库存单测与 BosConnector 分页修复（2026-12-16） | PASS | `mvn -B -f backend/pom.xml "-Dtest=InventoryBackCalculatorTest,InventoryMetricCalculatorTest,BosConnectorTest" test` | 本文件记录 | 库存反算/指标/金额 20 项 + BosConnector 桩按 0 基更新通过 |
| S2-B2 后端全量回归（2026-12-17，原生 PostgreSQL 16） | PASS | `mvn -B -f backend/pom.xml verify`（未设 BOS_* 环境变量） | `b2-backend-full.txt` | 194 项、0 失败、0 错误、10 跳过（env 门控真实联调/字典）；含新增 `InventoryAggregationTest` 7 项；BUILD SUCCESS |
| S2-B2 库存指标接入在线汇总链路（2026-12-17） | PASS | `mvn -B -f backend/pom.xml "-Dtest=InventoryAggregationTest" test`；真实对账 `InventoryReconcileLiveTest` 复跑 | `b2-backend-full.txt`、`b2-reconcile.txt` | `MetricCalculator` 支持库存 3 指标；`AggregationEngine` 经 `InventorySource` 接入库存快照/流水/成本，沿用范围二次过滤、分组与合计校验、缺成本不补零告警；真实数据经引擎复算 10 大类 `closing_inventory_qty=9741`、`inventory_amount=227619.18` 与直接计算完全一致 |
| S2-B2 库存对账验收总结（2026-12-17，已签字） | PASS（签字通过，GB 2026-12-16） | 汇总既有真实对账、归因与回归证据 | `../B2/B2-验收总结报告.md` | 3 指标均 PASS：12-15 数量/金额剔除补录后 L1 + 10 大类 L2 零差异、12 月售罄率 6/6、11-30 按 owner 确认基准；签字栏产品/技术负责人/口径 owner 均为 GB、2026-12-16；遗留 BK3/整月售罄率/在线链路接入为非阻断项 |

## 说明

- “PASS（mock）”只表示 WireMock 契约与本地逻辑通过，不代表真实 Bos 已连通；真实环境结论以 `t1-bos-probe.txt` 与 `t1-bos-live.txt` 为准。
- 2026-12-13 真实探针已通过：`ping` 成功，三张零售表可读，1000 行分页与 `count` 语义已验证；T1 真实环境由 `BLOCKED` 改为 `PASS`。
- 2026-12-14 完成 T3/T4/T6 真实联调：`erp.query` 处理链、ColumnLink 范围注入与 500 行真实明细汇总均通过；随后补齐 T4 完整网关（HTTP + 数据库字典 + 凭据解密 + 审计）3 项测试通过，并修复限额线程丢失租户上下文导致的 502，见 `t4-gateway-live.txt`。
- 证据不含真实密钥、完整签名或连接串；测试配置中的口令均为测试专用占位。
- 真实字典只存放在 Git 工作区之外的受控目录；`RealDictionaryImportTest` 通过本机环境变量 `CDAGENT_DICTIONARY_FILE` 指向该文件，未把字典内容提交进仓库。CI 无该文件时该测试跳过。
- 5 张表（25856、18127、19762、20883、16162）详情页返回 HTTP 500“异常 null”。客户已确认这些表在 ERP 内停用，按停用表忽略；`failedTableCount=5` 保留为导入事实，不再作为 BLOCKED 或待办。
- Testcontainers 通过本机环境变量 `DOCKER_HOST` 指向可用 Docker 引擎；未启动 Docker 时相关用例记 `BLOCKED`。
- 指标口径为 `2026.12-provisional` 暂定版本，`owner=待定`、`reconciliation=未对账`；客户签字前不构成已确认口径。
