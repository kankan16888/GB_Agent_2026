<!-- docs/p0/evidence/g1-readme.md -->
# G1 真实 Bos 连通证据

## 运行命令

先在当前终端设置 `BOS_*` 环境变量（值由客户测试环境提供，不写入仓库），确认变量存在：

```powershell
Get-ChildItem Env:BOS_*
mvn -q -f spike/pom.xml compile exec:java "-Dexec.mainClass=com.cdagent.spike.bos.BosProbeMain"
```

> 注意：`exec:java` 不会自动编译，必须先 `compile`；PowerShell 5 下 `-Dexec.mainClass` 需加引号。探针自身退出码 0/1/2 会被 Maven 包装为 `BUILD FAILURE`，以 `g1-real.json.status` 为准。

## 通过标准

- `g1-real.json.status = OK`，`rows ≥ 1`，`latencyMs` 已记录。
- 记录实际可用的 `sip_*` 传参位置（Query 参数或 Header）。信封固定为 `transactions` 包装，无裸数组（2026-12-13 客户确认）。
- 证据文件不得包含 `BOS_APPSECRET`。
