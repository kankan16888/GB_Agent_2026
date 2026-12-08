# G6 RLS 隔离与审计哈希链证据

## 结论

| 子项 | 结果 | 说明 |
|---|---|---|
| 审计哈希链（AuditChain） | **PASS** | 篡改 payload 后 `verify` 返回 false；未篡改返回 true |
| RLS 租户隔离（RlsProbeTest） | **BLOCKED** | 本机未安装 Docker，Testcontainers 无法启动 PostgreSQL 16 |

## 阻塞详情

运行命令：`mvn -f spike/pom.xml test -Dtest=RlsProbeTest`

```
java.lang.IllegalStateException: Could not find a valid Docker environment.
Please see logs and check configuration
```

## 待 Docker 到位后复核

1. `RlsProbeTest` 应通过：设置 `app.tenant_id` 后仅见本租户行；未设置时返回 0 行。
2. 全部探针回归通过后，G6 方可由 BLOCKED 转 PASS。
