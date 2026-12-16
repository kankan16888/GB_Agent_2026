# S3 证据索引

日期：2026-12-17（Asia/Shanghai）
环境：Windows PowerShell 5 + Java 21.0.13.1 + Maven 3.9.9 + Node 24.15.0 + npm 11.12.1 + Docker CLI 29.10.1（详见 `prep-env.txt`）。
约定：结论只能是 `PASS` / `FAIL` / `BLOCKED`；证据文件必须脱敏，不含密码、密钥、完整连接串或真实客户数据。

| 编号 | 结论 | 命令 / 来源 | 证据文件 | 备注 |
| --- | --- | --- | --- | --- |
| PREP-1 环境与仓库基线 | PASS | 逐项收集版本与目录 | `prep-env.txt` | Java/Maven/Node/npm/Git/Docker CLI 可用；工作区原有用户改动未触碰 |
| PREP-2 后端编译基线 | PASS | `mvn -q -f backend/pom.xml -DskipTests compile` | `prep-env.txt` | exit=0；准备阶段未重跑全量回归，沿用 S2 签字证据 194 项 |
| PREP-3 DSH 占位测试基线 | PASS | `npm --prefix dsh test` | `prep-env.txt` | 2 个占位测试通过 |
| PREP-4 G5 / DSH 前置 | BLOCKED | 本地未部署 DSH；npm 探测 | `prep-env.txt` | 无 DSH 版本/镜像摘要可锁定；S3-T1 先以 Fake runtime 验证协议，真实 DSH 绑定待环境 |
| PREP-5 S2 口径回写待办 | BLOCKED（S2 遗留） | 检查迁移与 `metric_definition` | `prep-env.txt` | 已签 `S2-B1-v1`/`S2-B2-v1` 尚未回写数据库，纳入 S3-T0 收尾 |
