# S2 证据索引

日期：2026-12-09（Asia/Shanghai）
分支：`feat/s1-base`（S2 从 S1 基线继续）

| 编号 | 结论 | 命令 | 证据文件 | 备注 |
|---|---|---|---|---|
| S2-T1 Bos 连接器（Mock 契约） | PASS（mock） | `mvn -q -f backend/pom.xml -Dtest=BosSignerTest,BosEnvelopeTest,SecretCipherTest,BosConnectorTest,AppPropertiesValidatorTest test` | `t1-bos.txt` | 21 个测试通过；分页、401 不重试、500/超时重试、错误归一、限流、密文往返 |
| S2-T1 真实 Bos 探针 | BLOCKED | `mvn -q -f backend/pom.xml "-Dexec.mainClass=com.cdagent.erp.ErpProbeMain" exec:java` | `t1-bos-probe.txt` | 缺 `BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET`；未连接真实环境 |
| S2-T1 全量回归（V5 迁移） | PASS | `mvn -B -f backend/pom.xml verify` | 本文件记录 | 64 个测试全部通过；Testcontainers 真实 PostgreSQL 16 上应用 V1–V5 |
| S2-T1 CI | PASS | `gh run watch 48295787077` | 本文件记录 | 提交 `25776d3`；backend/frontend/dsh 三个作业 success |

## 说明

- “PASS（mock）”只表示 WireMock 契约与本地逻辑通过，不代表真实 Bos 已连通；真实环境结论以 `t1-bos-probe.txt` 为准。
- 证据不含真实密钥、完整签名或连接串；测试配置中的口令均为测试专用占位。
