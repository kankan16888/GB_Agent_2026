# P0 证据索引

| 门 | 证据文件 | 结论 | 备注 |
|---|---|---|---|
| 环境 | `env-report.txt` | BLOCKED | Git/Java/Maven/Node/npm OK；Docker MISS（用户确认暂缓） |
| G1 | `g1-real.json`、`g1-readme.md` | BLOCKED | 签名/信封/分页本地验证通过；真实环境无凭据，记为 BLOCKED |
| G2 | `g2-benchmark.txt` | PASS | 200k 行 152ms；`-Xmx512m` 下 143ms |
| G3 | `g3-reconciliation.md` | BLOCKED | 三级对账逻辑通过；需客户 ERP 报表与签字 |
| G4 | `g4-sample.html` | PASS | 自包含/无外链/CSP/转义/下钻令牌全部通过；断网人工验收待补 |
| G5 | `../../spike/dsh/src/dsh-conformance.md` | BLOCKED | 契约与取消语义通过；本机无 DSH 实例，五项待实测 |
| G6 | `g6-rls-note.md` | BLOCKED | 审计哈希链 PASS；RLS 需 Docker（Testcontainers） |
| G7 | Maven 测试输出（`TemplateFillerTest`） | PASS | Excel 合并单元格/样式保留；HTML 克隆与转义 |

## 回归汇总

- Java：`mvn -f spike/pom.xml test "-Dtest=!RlsProbeTest"` → 17/17 PASS
- Java 全量：18 个测试，1 ERROR（`RlsProbeTest`：Docker 不可用），无 FAIL
- Node：`npm --prefix spike/dsh test` → 4/4 PASS
