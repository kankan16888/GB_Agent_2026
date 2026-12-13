# CDAgent S0：P0 验证执行计划

> **2026-12-13 更正**：本计划中「两种信封 `v08` / `v2`」的说法已被客户方推翻。所有 Bos 接口的业务参数统一封装为 `transactions=[{id, command, params}, ...]`，**不存在裸数组**。本文件中出现的 `BosEnvelope.v2`、`BOS_ENVELOPE=v2`、以及"顶层数组"表述均视为已废弃的错误假设，后续实现只保留 `transactions` 一种信封。S0 已执行内容作为历史留存，不做回溯修改。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 用最小探针证明或证伪设计中的 P0 门 G1–G7，产出可复现证据与 Go/No-Go 结论；本阶段不写产品功能代码。

**Architecture:** 独立 `spike/` Maven 探针工程（Java 21 + JUnit 5）与 `spike/dsh/` Node 探针工程；探针只依赖公开接口与测试替身，不接入产品模块，结论通过后即可丢弃。

**Tech Stack:** Java 21、JUnit 5、Testcontainers PostgreSQL 16、Apache POI、jsoup、Jackson、Node 24、TypeScript、Vitest。

**Spec:** [CDAgent 产品设计方案 v2.0](file:///C:/Users/Administrator/Desktop/AI%20Dev/TraeWorkSpace/CDAgent/docs/CDAgent-%E4%BA%A7%E5%93%81%E8%AE%BE%E8%AE%A1%E6%96%B9%E6%A1%88-v2.0.md)

**总计划:** [CDAgent v2.0 实施总计划](file:///C:/Users/Administrator/Desktop/AI%20Dev/TraeWorkSpace/CDAgent/docs/superpowers/plans/2026-12-08-cdagent-v2.0-master-plan.md)

---

## Global Constraints

- 本阶段只做验证：代码放 `spike/`，不进入 `backend/`、`frontend/`、`dsh/` 产品目录。
- 所有密钥、地址、账号只从环境变量读取；证据文件必须脱敏，禁止出现 `appSecret`、完整签名、真实客户数据。
- 访问真实 Bos 只用只读 `Query` / `GetObject`；禁止 `ExecuteSQL`、任何写命令。
- 真实环境凭据未到位时，门状态记 `BLOCKED`，**不得记为 PASS**。
- 测试数据固定：日期区间 `2026-11-24` 至 `2026-11-30`，租户 `11111111-1111-1111-1111-111111111111` / `22222222-2222-2222-2222-222222222222`，门店 `S001/S002`。
- 每个任务结束必须提交 commit；提交信息用 `spike:` 前缀。
- 命令默认在仓库根目录、Windows PowerShell 5 下执行。
- 证据统一存 `docs/p0/evidence/`，报告存 `docs/p0/P0-验证报告.md`。

## Gate 状态规则

| 状态 | 含义 | 是否可进入下一阶段 |
|---|---|---|
| PASS | 探针通过，证据齐全 | 是 |
| FAIL | 探针失败，方案需调整 | 否，必须修复或重设范围 |
| BLOCKED | 外部依赖缺失（环境/凭据/客户数据） | 仅可开展不依赖该门的任务，且不得承诺演示日期 |

---

### Task 0: 环境基线与工具链

**Files:**
- Create: `infra/scripts/check-env.ps1`
- Create: `docs/p0/evidence/env-report.txt`（脚本生成）

**Interfaces:**
- Consumes: 无。
- Produces: `check-env.ps1` 在工具齐全时退出码 `0`，缺失时退出码 `1` 并列出缺失项；证据文件包含每个工具的版本。

- [ ] **Step 1: 写环境检查脚本**

```powershell
# infra/scripts/check-env.ps1
$ErrorActionPreference = 'Stop'
$evidence = 'docs/p0/evidence/env-report.txt'
New-Item -ItemType Directory -Force -Path 'docs/p0/evidence' | Out-Null
"CDAgent environment check $(Get-Date -Format o)" | Out-File -Encoding utf8 $evidence

$required = @(
  @{ Name = 'git';    Command = 'git --version' },
  @{ Name = 'java';   Command = 'java -version' },
  @{ Name = 'mvn';    Command = 'mvn -v' },
  @{ Name = 'node';   Command = 'node -v' },
  @{ Name = 'npm';    Command = 'npm -v' },
  @{ Name = 'docker'; Command = 'docker --version' }
)

$missing = @()
foreach ($item in $required) {
  $output = cmd /c "$($item.Command) 2>&1"
  if ($LASTEXITCODE -eq 0) {
    $line = "[OK]   $($item.Name): $($output[0])"
  } else {
    $line = "[MISS] $($item.Name)"
    $missing += $item.Name
  }
  $line | Tee-Object -FilePath $evidence -Append
}

if ($missing.Count -gt 0) {
  "Missing: $($missing -join ', ')" | Tee-Object -FilePath $evidence -Append
  exit 1
}
'All required tools are available.' | Tee-Object -FilePath $evidence -Append
exit 0
```

- [ ] **Step 2: 运行并确认失败**

Run: `powershell -ExecutionPolicy Bypass -File infra/scripts/check-env.ps1; $LASTEXITCODE`
Expected: 退出码 `1`；`env-report.txt` 中 Git、Java、Maven、Docker 至少各有一行 `[MISS]`（本机实测 Node 已存在）。

- [ ] **Step 3: 安装缺失工具**

在**管理员** PowerShell 中执行（已安装的会跳过）：

```powershell
winget install --id Git.Git -e --source winget
winget install --id EclipseAdoptium.Temurin.21.JDK -e --source winget
winget install --id Apache.Maven -e --source winget
winget install --id Docker.DockerDesktop -e --source winget
```

安装后关闭并重开终端；启动 Docker Desktop，确认 `docker info` 成功。若 `winget` 不可用，改用各工具官方安装包，版本要求：Git ≥ 2.40、Temurin JDK 21、Maven ≥ 3.9、Docker Desktop ≥ 4.30（含 Compose v2）。

- [ ] **Step 4: 重跑并确认通过**

Run: `powershell -ExecutionPolicy Bypass -File infra/scripts/check-env.ps1; $LASTEXITCODE`
Expected: 退出码 `0`；输出 `All required tools are available.`。

- [ ] **Step 5: 初始化仓库并提交**

```gitignore
# .gitignore
target/
node_modules/
.env
docs/p0/evidence/*-raw.*
```

```bash
git init
git add infra/scripts/check-env.ps1 docs/p0/evidence/env-report.txt .gitignore
git commit -m "spike: add environment baseline check"
```

---

### Task 1: Spike 工作区与构建

**Files:**
- Create: `spike/pom.xml`
- Create: `spike/src/test/java/com/cdagent/spike/SmokeTest.java`
- Create: `spike/dsh/package.json`
- Create: `spike/dsh/tsconfig.json`
- Create: `spike/dsh/src/smoke.test.ts`

**Interfaces:**
- Consumes: Task 0 的 JDK 21、Maven、Node。
- Produces: `mvn -f spike/pom.xml test` 与 `npm --prefix spike/dsh test` 均可运行；后续任务只在该工程内加类。

- [ ] **Step 1: 写失败的 Java 冒烟测试**

```java
// spike/src/test/java/com/cdagent/spike/SmokeTest.java
package com.cdagent.spike;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SmokeTest {
    @Test
    void java21IsAvailable() {
        assertEquals(21, Runtime.version().feature());
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=SmokeTest`
Expected: FAIL，提示 `spike/pom.xml` 不存在或无法解析工程。

- [ ] **Step 3: 创建 Maven 与 Node 工程**

```xml
<!-- spike/pom.xml -->
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.cdagent.spike</groupId>
  <artifactId>cdagent-spike</artifactId>
  <version>0.0.1-SNAPSHOT</version>

  <properties>
    <maven.compiler.release>21</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <junit.version>5.10.2</junit.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>org.junit.jupiter</groupId>
      <artifactId>junit-jupiter</artifactId>
      <version>${junit.version}</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.testcontainers</groupId>
      <artifactId>junit-jupiter</artifactId>
      <version>1.20.1</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.testcontainers</groupId>
      <artifactId>postgresql</artifactId>
      <version>1.20.1</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.postgresql</groupId>
      <artifactId>postgresql</artifactId>
      <version>42.7.3</version>
      <scope>test</scope>
    </dependency>
    <dependency>
      <groupId>org.apache.poi</groupId>
      <artifactId>poi-ooxml</artifactId>
      <version>5.3.0</version>
    </dependency>
    <dependency>
      <groupId>org.jsoup</groupId>
      <artifactId>jsoup</artifactId>
      <version>1.17.2</version>
    </dependency>
    <dependency>
      <groupId>com.fasterxml.jackson.core</groupId>
      <artifactId>jackson-databind</artifactId>
      <version>2.17.2</version>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-surefire-plugin</artifactId>
        <version>3.2.5</version>
      </plugin>
    </plugins>
  </build>
</project>
```

```json
{
  "name": "cdagent-dsh-spike",
  "private": true,
  "type": "module",
  "scripts": {
    "test": "vitest run"
  },
  "devDependencies": {
    "typescript": "^5.6.2",
    "vitest": "^2.1.1"
  }
}
```

```json
{
  "compilerOptions": {
    "target": "ES2022",
    "module": "ES2022",
    "moduleResolution": "bundler",
    "strict": true,
    "skipLibCheck": true
  },
  "include": ["src"]
}
```

```ts
// spike/dsh/src/smoke.test.ts
import { describe, expect, it } from 'vitest';

describe('dsh spike smoke', () => {
  it('runs on node 24', () => {
    expect(Number(process.versions.node.split('.')[0])).toBeGreaterThanOrEqual(24);
  });
});
```

- [ ] **Step 4: 运行并确认通过**

Run:
```bash
mvn -q -f spike/pom.xml test -Dtest=SmokeTest
npm --prefix spike/dsh install
npm --prefix spike/dsh test
```
Expected: Maven `BUILD SUCCESS`；Vitest `1 passed`。

- [ ] **Step 5: 提交**

```bash
git add spike
git commit -m "spike: bootstrap java and node probe workspaces"
```

---

### Task 2: G1a — Bos 签名与信封探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosSigner.java`
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosEnvelope.java`
- Test: `spike/src/test/java/com/cdagent/spike/bos/BosSignerTest.java`

**Interfaces:**
- Consumes: Task 1 工程。
- Produces: `BosSigner.sign(appkey, timestamp, appSecret)` 返回 32 位小写 MD5；`BosSigner.timestamp(Instant)` 返回 `yyyy-MM-dd HH:mm:ss.SSS`（Asia/Shanghai）；`BosEnvelope.v08(command, params)` 返回带 `transactions` 包装的 Map。~~`BosEnvelope.v2` 返回顶层数组~~（2026-12-13 更正：Bos 不存在裸数组信封，该方法作废）。

- [ ] **Step 1: 写失败测试（含固定签名向量）**

```java
// spike/src/test/java/com/cdagent/spike/bos/BosSignerTest.java
package com.cdagent.spike.bos;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BosSignerTest {

    @Test
    void signsWithMd5Lowercase() {
        // appkey=demo-appkey, timestamp=2026-12-08 10:00:00.000, appSecret=md5("123456")
        assertEquals(
            "0cf9ea43c158e23d826687fbc789a91d",
            BosSigner.sign("demo-appkey", "2026-12-08 10:00:00.000", "e10adc3949ba59abbe56e057f20f883e")
        );
    }

    @Test
    void formatsTimestampWithMillisInShanghai() {
        Instant fixed = Instant.parse("2026-12-08T02:00:00Z");
        assertEquals("2026-12-08 10:00:00.000", BosSigner.timestamp(fixed, ZoneId.of("Asia/Shanghai")));
    }

    @Test
    void buildsBothEnvelopeShapes() throws Exception {
        var params = Map.<String, Object>of("table", "C_ORDER", "range", 1);
        var mapper = new ObjectMapper();

        var v08 = mapper.writeValueAsString(BosEnvelope.v08("Query", params));
        var v2 = mapper.writeValueAsString(BosEnvelope.v2("Query", params));

        assertTrue(v08.contains("\"transactions\""));
        assertTrue(v08.contains("\"command\":\"Query\""));
        assertTrue(v2.startsWith("["));
        assertTrue(v2.contains("\"command\":\"Query\""));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=BosSignerTest`
Expected: FAIL，`BosSigner` / `BosEnvelope` 不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/bos/BosSigner.java
package com.cdagent.spike.bos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class BosSigner {

    private static final DateTimeFormatter TS =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private BosSigner() {}

    public static String sign(String appkey, String timestamp, String appSecret) {
        try {
            var digest = MessageDigest.getInstance("MD5")
                .digest((appkey + timestamp + appSecret).getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder(32);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }

    public static String timestamp(Instant now, ZoneId zone) {
        return TS.format(now.atZone(zone));
    }
}
```

```java
// spike/src/main/java/com/cdagent/spike/bos/BosEnvelope.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public final class BosEnvelope {

    private BosEnvelope() {}

    public static Map<String, Object> v08(String command, Map<String, Object> params) {
        return Map.of("transactions", List.of(command(command, params)));
    }

    public static List<Map<String, Object>> v2(String command, Map<String, Object> params) {
        return List.of(command(command, params));
    }

    private static Map<String, Object> command(String command, Map<String, Object> params) {
        return Map.of("id", "1", "command", command, "params", params);
    }
}
```

- [ ] **Step 4: 运行并确认通过**

Run: `mvn -q -f spike/pom.xml test -Dtest=BosSignerTest`
Expected: PASS，3 个测试全绿。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/bos spike/src/test/java/com/cdagent/spike/bos
git commit -m "spike: verify bos md5 signature and envelope shapes"
```

---

### Task 3: G1b — 分页拉全与行数截断探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosClient.java`
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosPage.java`
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosQueryPager.java`
- Test: `spike/src/test/java/com/cdagent/spike/bos/BosQueryPagerTest.java`

**Interfaces:**
- Consumes: Task 2 的签名与信封（本任务用测试替身，不发 HTTP）。
- Produces: `BosClient.query(table, columns, params, start, range)` 返回 `BosPage(rows,total)`；`BosQueryPager.fetchAll(...)` 返回 `PagedRows(rows,total,truncated)`，按 `start` 递增拉取直到总数为 0 或达到 `maxRows`。

- [ ] **Step 1: 写失败测试**

```java
// spike/src/test/java/com/cdagent/spike/bos/BosQueryPagerTest.java
package com.cdagent.spike.bos;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BosQueryPagerTest {

    @Test
    void fetchesAllPagesUntilTotal() {
        var client = new FakeBosClient(250, 100);
        var pager = new BosQueryPager(client, 100, 200_000);

        var result = pager.fetchAll("C_ORDER", List.of("ID"), Map.of());

        assertEquals(250, result.rows().size());
        assertEquals(250, result.total());
        assertFalse(result.truncated());
        assertEquals(List.of(0, 100, 200), client.starts);
    }

    @Test
    void marksTruncatedWhenMaxRowsReached() {
        var client = new FakeBosClient(500, 100);
        var pager = new BosQueryPager(client, 100, 150);

        var result = pager.fetchAll("C_ORDER", List.of("ID"), Map.of());

        assertEquals(150, result.rows().size());
        assertTrue(result.truncated());
    }

    private static final class FakeBosClient implements BosClient {
        private final int total;
        private final int pageSize;
        final List<Integer> starts = new ArrayList<>();

        FakeBosClient(int total, int pageSize) {
            this.total = total;
            this.pageSize = pageSize;
        }

        @Override
        public BosPage query(String table, List<String> columns, Map<String, Object> params,
                             int start, int range) {
            starts.add(start);
            int remaining = Math.max(0, total - start);
            int size = Math.min(range, Math.min(pageSize, remaining));
            var rows = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < size; i++) {
                rows.add(Map.of("ID", start + i));
            }
            return new BosPage(rows, total);
        }
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=BosQueryPagerTest`
Expected: FAIL，`BosClient` / `BosPage` / `BosQueryPager` 不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/bos/BosPage.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public record BosPage(List<Map<String, Object>> rows, int total) {}
```

```java
// spike/src/main/java/com/cdagent/spike/bos/BosClient.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public interface BosClient {
    BosPage query(String table, List<String> columns, Map<String, Object> params, int start, int range);
}
```

```java
// spike/src/main/java/com/cdagent/spike/bos/BosQueryPager.java
package com.cdagent.spike.bos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class BosQueryPager {

    public record PagedRows(List<Map<String, Object>> rows, int total, boolean truncated) {}

    private final BosClient client;
    private final int pageSize;
    private final int maxRows;

    public BosQueryPager(BosClient client, int pageSize, int maxRows) {
        this.client = client;
        this.pageSize = pageSize;
        this.maxRows = maxRows;
    }

    public PagedRows fetchAll(String table, List<String> columns, Map<String, Object> params) {
        var all = new ArrayList<Map<String, Object>>();
        int start = 0;
        int total = -1;

        while (true) {
            var page = client.query(table, columns, params, start, pageSize);
            if (total < 0) {
                total = page.total();
            }
            all.addAll(page.rows());

            if (page.rows().isEmpty() || all.size() >= total) {
                break;
            }
            if (all.size() >= maxRows) {
                break;
            }
            start += page.rows().size();
        }

        boolean truncated = all.size() > maxRows || (total > maxRows && all.size() >= maxRows);
        var limited = truncated ? new ArrayList<>(all.subList(0, maxRows)) : all;
        return new PagedRows(List.copyOf(limited), total, truncated);
    }
}
```

- [ ] **Step 4: 运行并确认通过**

Run: `mvn -q -f spike/pom.xml test -Dtest=BosQueryPagerTest`
Expected: PASS，2 个测试全绿；请求起始位置依次为 `0,100,200`。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/bos spike/src/test/java/com/cdagent/spike/bos
git commit -m "spike: verify bos pagination and row truncation"
```

---

### Task 4: G1c — 真实 Bos 连通探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/bos/BosProbeMain.java`
- Create: `docs/p0/evidence/g1-real.json`（运行生成）
- Create: `docs/p0/evidence/g1-readme.md`

**Interfaces:**
- Consumes: 环境变量 `BOS_BASE_URL`、`BOS_APPKEY`、`BOS_APPSECRET`、`BOS_ENVELOPE`（历史参数，合法值仅 `v08`）、`BOS_TABLE`、`BOS_COLUMNS`（逗号分隔）。2026-12-13 更正：`v2` 取值作废，Bos 无裸数组信封。
- Produces: 打印并写入 `g1-real.json`，字段：`status`（`OK`/`FAILED`/`BLOCKED`）、`httpStatus`、`sipStatus`、`rows`、`latencyMs`、`envelope`、`table`、`error`；退出码 `0=OK`、`1=FAILED`、`2=BLOCKED`。

- [ ] **Step 1: 写探针（失败优先：先写 README 验收命令）**

````markdown
<!-- docs/p0/evidence/g1-readme.md -->
# G1 真实 Bos 连通证据

## 运行命令

先在当前终端设置 `BOS_*` 环境变量（值由客户测试环境提供，不写入仓库），确认变量存在：

```powershell
Get-ChildItem Env:BOS_*
mvn -q -f spike/pom.xml exec:java -Dexec.mainClass=com.cdagent.spike.bos.BosProbeMain
```

## 通过标准

- `g1-real.json.status = OK`，`rows ≥ 1`，`latencyMs` 已记录。
- 记录实际可用的 `sip_*` 传参位置（Query 参数或 Header）。信封固定为 `transactions` 包装，无裸数组（2026-12-13 客户确认）。
- 证据文件不得包含 `BOS_APPSECRET`。
````

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml exec:java -Dexec.mainClass=com.cdagent.spike.bos.BosProbeMain`
Expected: FAIL，主类不存在（或未配置 exec 插件）。

- [ ] **Step 3: 写探针实现**

```java
// spike/src/main/java/com/cdagent/spike/bos/BosProbeMain.java
package com.cdagent.spike.bos;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BosProbeMain {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        String base = env("BOS_BASE_URL");
        String appkey = env("BOS_APPKEY");
        String secret = env("BOS_APPSECRET");
        if (base == null || appkey == null || secret == null) {
            write(Map.of("status", "BLOCKED", "error", "missing BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET"));
            System.exit(2);
        }

        String envelope = "v08"; // 2026-12-13 更正：Bos 仅此一种信封，无裸数组
        String table = envOrDefault("BOS_TABLE", "C_ORDER");
        List<String> columns = List.of(envOrDefault("BOS_COLUMNS", "ID,AK").split(","));
        String ts = BosSigner.timestamp(Instant.now(), ZoneId.of("Asia/Shanghai"));
        String sign = BosSigner.sign(appkey, ts, secret);

        Map<String, Object> params = Map.of("table", table, "columns", columns, "start", 0, "range", 1);
        Object body = BosEnvelope.v08("Query", params); // 2026-12-13 更正：Bos 只支持 transactions 信封，原 v2 裸数组分支作废

        long begin = System.currentTimeMillis();
        var request = HttpRequest.newBuilder(URI.create(base + "?sip_appkey=" + appkey
                + "&sip_timestamp=" + java.net.URLEncoder.encode(ts, java.nio.charset.StandardCharsets.UTF_8)
                + "&sip_sign=" + sign))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
            .build();

        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        long latency = System.currentTimeMillis() - begin;

        String sip = response.headers().firstValue("sip_status").orElse("");
        boolean ok = response.statusCode() / 100 == 2 && ("9999".equals(sip) || sip.isEmpty());
        var result = new LinkedHashMap<String, Object>();
        result.put("status", ok ? "OK" : "FAILED");
        result.put("httpStatus", response.statusCode());
        result.put("sipStatus", sip);
        result.put("latencyMs", latency);
        result.put("envelope", envelope);
        result.put("table", table);
        result.put("rows", countRows(response.body()));
        result.put("error", ok ? "" : truncate(response.body()));
        write(result);
        System.exit("OK".equals(result.get("status")) ? 0 : 1);
    }

    private static int countRows(String body) {
        try {
            var node = MAPPER.readTree(body);
            var rows = node.isArray() && node.size() > 0 ? node.get(0).get("rows") : null;
            return rows != null && rows.isArray() ? rows.size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String truncate(String value) {
        return value == null ? "" : value.substring(0, Math.min(300, value.length()));
    }

    private static String env(String name) {
        var value = System.getenv(name);
        return value == null || value.isBlank() ? null : value;
    }

    private static String envOrDefault(String name, String fallback) {
        var value = env(name);
        return value == null ? fallback : value;
    }

    private static void write(Map<String, Object> result) throws Exception {
        Path path = Path.of("docs/p0/evidence/g1-real.json");
        Files.createDirectories(path.getParent());
        Files.writeString(path, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result));
        System.out.println(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }
}
```

在 `spike/pom.xml` 增加 exec 插件：

```xml
<plugin>
  <groupId>org.codehaus.mojo</groupId>
  <artifactId>exec-maven-plugin</artifactId>
  <version>3.3.0</version>
</plugin>
```

- [ ] **Step 4: 运行并记录门状态**

Run: `mvn -q -f spike/pom.xml exec:java -Dexec.mainClass=com.cdagent.spike.bos.BosProbeMain`
Expected:
- 无凭据：退出码 `2`，`g1-real.json.status = BLOCKED`；G1 记 BLOCKED。
- 有凭据且成功：退出码 `0`，`status = OK`、`rows ≥ 1`；G1 记 PASS。
- 有凭据但失败：退出码 `1`，记录 `httpStatus`/`sipStatus`/`error`；若返回签名或“缺少 appkey”类错误，把 `sip_appkey/sip_timestamp/sip_sign` 从 Query 参数改到请求 Header 重试，并在 `g1-readme.md` 记录实际可用位置；仍失败则 G1 记 FAIL 并修正签名、信封或字段。

- [ ] **Step 5: 提交**

```bash
git add spike/pom.xml spike/src/main/java/com/cdagent/spike/bos/BosProbeMain.java docs/p0/evidence/g1-readme.md docs/p0/evidence/g1-real.json
git commit -m "spike: add real bos connectivity probe"
```

> `g1-real.json` 提交前必须确认不含密钥；如含客户环境地址，改为提交脱敏版本。

---

### Task 5: G2 — 本地汇总与性能探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/agg/SaleRow.java`
- Create: `spike/src/main/java/com/cdagent/spike/agg/AggregationEngine.java`
- Test: `spike/src/test/java/com/cdagent/spike/agg/AggregationEngineTest.java`
- Test: `spike/src/test/java/com/cdagent/spike/agg/AggregationBenchmarkTest.java`

**Interfaces:**
- Consumes: Task 1 工程。
- Produces: `AggregationEngine.aggregate(List<SaleRow> rows, Map<String,Integer> inventoryBySku)` 返回 `AggregationResult(totalQty,totalAmount,totalTagAmount,discountRate,sellThroughRate,byStore)`；仅统计 `status="已审核"`；比例保留 2 位、`HALF_UP`。

- [ ] **Step 1: 写失败测试（手算样例 + 200k 基准）**

```java
// spike/src/test/java/com/cdagent/spike/agg/AggregationEngineTest.java
package com.cdagent.spike.agg;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AggregationEngineTest {

    private static SaleRow row(String store, String sku, String status, int qty,
                               String amount, String tag) {
        return new SaleRow(store, sku, "女装", status, qty,
            new BigDecimal(amount), new BigDecimal(tag));
    }

    @Test
    void aggregatesOnlyValidRowsWithHandCalculatedValues() {
        var rows = List.of(
            row("S001", "SKU-A", "已审核", 2, "200.00", "300.00"),
            row("S001", "SKU-B", "已审核", 1, "100.00", "150.00"),
            row("S002", "SKU-A", "已审核", 3, "270.00", "450.00"),
            row("S002", "SKU-C", "已审核", 1, "50.00", "100.00"),
            row("S001", "SKU-A", "已取消", 9, "900.00", "1350.00")
        );
        var inventory = Map.of("SKU-A", 10, "SKU-B", 5, "SKU-C", 5);

        var result = new AggregationEngine().aggregate(rows, inventory);

        assertEquals(7, result.totalQty());
        assertEquals(new BigDecimal("620.00"), result.totalAmount());
        assertEquals(new BigDecimal("1000.00"), result.totalTagAmount());
        assertEquals(new BigDecimal("62.00"), result.discountRate());
        assertEquals(new BigDecimal("25.93"), result.sellThroughRate());
        assertEquals(2, result.byStore().size());
        assertEquals(new BigDecimal("300.00"), result.byStore().get(0).amount());
        assertEquals(new BigDecimal("320.00"), result.byStore().get(1).amount());
    }
}
```

```java
// spike/src/test/java/com/cdagent/spike/agg/AggregationBenchmarkTest.java
package com.cdagent.spike.agg;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AggregationBenchmarkTest {

    @Test
    void aggregates200kRowsWithin30Seconds() {
        int count = 200_000;
        long expectedQty = 0;
        List<SaleRow> rows = new ArrayList<>(count);
        Map<String, Integer> inventory = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int sku = i % 1000;
            int qty = (i % 3) + 1;
            expectedQty += qty;
            rows.add(new SaleRow(
                "S" + (i % 200), "SKU-" + sku, "品类-" + (sku % 20), "已审核",
                qty, new BigDecimal("100.00"), new BigDecimal("150.00")));
            inventory.put("SKU-" + sku, 50);
        }

        var engine = new AggregationEngine();
        long begin = System.nanoTime();
        var result = assertTimeoutPreemptively(Duration.ofSeconds(30),
            () -> engine.aggregate(rows, inventory));
        long ms = (System.nanoTime() - begin) / 1_000_000;

        assertEquals(expectedQty, result.totalQty());
        System.out.printf("G2 benchmark: rows=%d, elapsedMs=%d, totalAmount=%s%n",
            count, ms, result.totalAmount());
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=AggregationEngineTest`
Expected: FAIL，`SaleRow` / `AggregationEngine` 不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/agg/SaleRow.java
package com.cdagent.spike.agg;

import java.math.BigDecimal;

public record SaleRow(
    String storeId,
    String sku,
    String category,
    String status,
    int qty,
    BigDecimal amount,
    BigDecimal tagAmount
) {}
```

```java
// spike/src/main/java/com/cdagent/spike/agg/AggregationEngine.java
package com.cdagent.spike.agg;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AggregationEngine {

    public record StoreTotal(String storeId, int qty, BigDecimal amount, BigDecimal tagAmount) {}

    public record AggregationResult(
        int totalQty,
        BigDecimal totalAmount,
        BigDecimal totalTagAmount,
        BigDecimal discountRate,
        BigDecimal sellThroughRate,
        List<StoreTotal> byStore
    ) {}

    public AggregationResult aggregate(List<SaleRow> rows, Map<String, Integer> inventoryBySku) {
        int qty = 0;
        BigDecimal amount = BigDecimal.ZERO;
        BigDecimal tag = BigDecimal.ZERO;
        Map<String, int[]> storeQty = new LinkedHashMap<>();
        Map<String, BigDecimal[]> storeAmount = new LinkedHashMap<>();

        for (SaleRow row : rows) {
            if (!"已审核".equals(row.status())) {
                continue;
            }
            qty += row.qty();
            amount = amount.add(row.amount());
            tag = tag.add(row.tagAmount());

            storeQty.computeIfAbsent(row.storeId(), k -> new int[1])[0] += row.qty();
            var bucket = storeAmount.computeIfAbsent(row.storeId(),
                k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            bucket[0] = bucket[0].add(row.amount());
            bucket[1] = bucket[1].add(row.tagAmount());
        }

        int inventoryTotal = inventoryBySku.values().stream().mapToInt(Integer::intValue).sum();
        BigDecimal discount = tag.signum() == 0 ? BigDecimal.ZERO
            : amount.multiply(BigDecimal.valueOf(100)).divide(tag, 2, RoundingMode.HALF_UP);
        int denominator = qty + inventoryTotal;
        BigDecimal sellThrough = denominator == 0 ? BigDecimal.ZERO
            : BigDecimal.valueOf(qty).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);

        List<StoreTotal> byStore = new ArrayList<>();
        storeQty.forEach((store, q) -> {
            var a = storeAmount.get(store);
            byStore.add(new StoreTotal(store, q[0], a[0].setScale(2, RoundingMode.HALF_UP),
                a[1].setScale(2, RoundingMode.HALF_UP)));
        });

        return new AggregationResult(qty, amount.setScale(2, RoundingMode.HALF_UP),
            tag.setScale(2, RoundingMode.HALF_UP), discount, sellThrough, byStore);
    }
}
```

- [ ] **Step 4: 运行并记录性能**

Run: `mvn -q -f spike/pom.xml test -Dtest=AggregationEngineTest,AggregationBenchmarkTest`
Expected: PASS；控制台输出 `G2 benchmark: rows=200000, elapsedMs=<实测>, ...`。把实测值写入 `docs/p0/evidence/g2-benchmark.txt`。通过标准：`elapsedMs ≤ 30000` 且内存峰值不超过 512MB（用 `-Xmx512m` 重跑一次确认）。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/agg spike/src/test/java/com/cdagent/spike/agg docs/p0/evidence/g2-benchmark.txt
git commit -m "spike: verify local aggregation correctness and 200k-row performance"
```

---

### Task 6: G3 — 三级对账探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/reconcile/Reconciler.java`
- Test: `spike/src/test/java/com/cdagent/spike/reconcile/ReconcilerTest.java`
- Create: `docs/p0/evidence/g3-reconciliation.md`

**Interfaces:**
- Consumes: Task 5 的聚合结果（本任务用测试数据）。
- Produces: `Reconciler.reconcile(platformTotal, erpTotal, platformByGroup, erpByGroup, platformRows, erpRows)` 返回 `Report(l1Diff,l2Diffs,l3Diffs,passed)`；`passed` 要求 L1 差值为 0、L2 每组差值为 0、L3 行集合完全一致。

- [ ] **Step 1: 写失败测试**

```java
// spike/src/test/java/com/cdagent/spike/reconcile/ReconcilerTest.java
package com.cdagent.spike.reconcile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReconcilerTest {

    @Test
    void detectsL1L2L3Differences() {
        var platform = new Reconciler.Input(
            new BigDecimal("1000.00"),
            Map.of("S001", new BigDecimal("600.00"), "S002", new BigDecimal("400.00")),
            List.of("S001|SKU-A|2", "S002|SKU-B|3"));
        var erp = new Reconciler.Input(
            new BigDecimal("1000.00"),
            Map.of("S001", new BigDecimal("600.00"), "S002", new BigDecimal("390.00")),
            List.of("S001|SKU-A|2", "S002|SKU-B|4"));

        var report = new Reconciler().reconcile(platform, erp);

        assertFalse(report.passed());
        assertEquals(0, report.l1Diff().compareTo(BigDecimal.ZERO));
        assertEquals(1, report.l2Diffs().size());
        assertEquals("S002", report.l2Diffs().get(0).key());
        assertEquals(1, report.l3Diffs().size());
    }

    @Test
    void passesWhenAllThreeLevelsMatch() {
        var same = new Reconciler.Input(
            new BigDecimal("100.00"), Map.of("S001", new BigDecimal("100.00")),
            List.of("S001|SKU-A|1"));
        assertTrue(new Reconciler().reconcile(same, same).passed());
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=ReconcilerTest`
Expected: FAIL，`Reconciler` 不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/reconcile/Reconciler.java
package com.cdagent.spike.reconcile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Reconciler {

    public record Input(BigDecimal total, Map<String, BigDecimal> byGroup, List<String> rows) {}

    public record Difference(String key, BigDecimal platform, BigDecimal erp, BigDecimal diff) {}

    public record Report(BigDecimal l1Diff, List<Difference> l2Diffs, List<Difference> l3Diffs, boolean passed) {}

    public Report reconcile(Input platform, Input erp) {
        BigDecimal l1 = platform.total().subtract(erp.total()).setScale(2, RoundingMode.HALF_UP);

        Set<String> groups = new LinkedHashSet<>(platform.byGroup().keySet());
        groups.addAll(erp.byGroup().keySet());
        List<Difference> l2 = new ArrayList<>();
        for (String group : groups) {
            BigDecimal p = platform.byGroup().getOrDefault(group, BigDecimal.ZERO);
            BigDecimal e = erp.byGroup().getOrDefault(group, BigDecimal.ZERO);
            if (p.compareTo(e) != 0) {
                l2.add(new Difference(group, p, e, p.subtract(e)));
            }
        }

        List<Difference> l3 = new ArrayList<>();
        Set<String> pRows = new HashSet<>(platform.rows());
        Set<String> eRows = new HashSet<>(erp.rows());
        pRows.stream().filter(r -> !eRows.contains(r))
            .forEach(r -> l3.add(new Difference(r, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        eRows.stream().filter(r -> !pRows.contains(r))
            .forEach(r -> l3.add(new Difference(r, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));

        boolean passed = l1.compareTo(BigDecimal.ZERO) == 0 && l2.isEmpty() && l3.isEmpty();
        return new Report(l1, l2, l3, passed);
    }
}
```

- [ ] **Step 4: 运行并记录真实对账**

Run: `mvn -q -f spike/pom.xml test -Dtest=ReconcilerTest`
Expected: PASS，2 个测试全绿。

真实环境到位后，用平台聚合值与客户 ERP 报表值填充 `docs/p0/evidence/g3-reconciliation.md` 的三级表格，并附客户签字行。未到位时 G3 记 `BLOCKED`。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/reconcile spike/src/test/java/com/cdagent/spike/reconcile docs/p0/evidence/g3-reconciliation.md
git commit -m "spike: verify three-level reconciliation logic"
```

---

### Task 7: G4 — HTML 自包含与回跳下钻探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/report/ReportHtmlRenderer.java`
- Create: `spike/src/main/java/com/cdagent/spike/report/DrillTokenService.java`
- Test: `spike/src/test/java/com/cdagent/spike/report/ReportHtmlRendererTest.java`
- Test: `spike/src/test/java/com/cdagent/spike/report/DrillTokenServiceTest.java`

**Interfaces:**
- Consumes: Task 1 工程（jsoup、Jackson）。
- Produces: `ReportHtmlRenderer.render(title, rows, artifactId, now)` 返回自包含 HTML，门店单元格带 `data-drill`；`DrillTokenService(secret).mint(claims,now)` / `verify(token,now)` 使用 HMAC-SHA256、5 分钟过期。

- [ ] **Step 1: 写失败测试**

```java
// spike/src/test/java/com/cdagent/spike/report/ReportHtmlRendererTest.java
package com.cdagent.spike.report;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReportHtmlRendererTest {

    @Test
    void rendersSelfContainedDrillableHtmlAndEscapesInjection() {
        var rows = List.of(
            Map.of("store", "S001", "qty", "2", "amount", "200.00"),
            Map.<String, String>of("store", "</script><img src=x onerror=alert(1)>", "qty", "1", "amount", "100.00")
        );

        String html = new ReportHtmlRenderer().render("门店周报", rows, "art_001", Instant.parse("2026-12-08T02:00:00Z"));

        var doc = Jsoup.parse(html);
        assertEquals(2, doc.select("[data-drill]").size());
        assertTrue(doc.select("script").toString().contains("<\\/script>"));
        assertFalse(html.contains("</script><img"));
        assertTrue(doc.select("[src^=http], [href^=http]").isEmpty());
        assertTrue(html.contains("default-src 'none'"));
    }
}
```

```java
// spike/src/test/java/com/cdagent/spike/report/DrillTokenServiceTest.java
package com.cdagent.spike.report;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class DrillTokenServiceTest {

    private final Instant now = Instant.parse("2026-12-08T02:00:00Z");
    private final DrillTokenService service = new DrillTokenService("test-secret-32-bytes-long-000000");

    @Test
    void verifiesMintedTokenAndRejectsTampering() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.plusSeconds(300));
        String token = service.mint(claims);

        assertEquals("S001", service.verify(token, now).value());

        String tampered = token.replace("S001", "S002");
        assertThrows(SecurityException.class, () -> service.verify(tampered, now));
    }

    @Test
    void rejectsExpiredToken() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.minusSeconds(1));
        String token = service.mint(claims);

        assertThrows(SecurityException.class, () -> service.verify(token, now));
    }

    @Test
    void rejectsTokenUsedByAnotherUser() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.plusSeconds(300));
        String token = service.mint(claims);

        assertThrows(SecurityException.class,
            () -> service.verifyFor(token, "tnt_001", "u_999", now));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=ReportHtmlRendererTest,DrillTokenServiceTest`
Expected: FAIL，两个类不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/report/ReportHtmlRenderer.java
package com.cdagent.spike.report;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ReportHtmlRenderer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String render(String title, List<Map<String, String>> rows, String artifactId, Instant now) {
        String json = toSafeJson(rows);
        StringBuilder body = new StringBuilder();
        for (Map<String, String> row : rows) {
            body.append("<tr><td data-drill=\"store:")
                .append(escape(row.get("store")))
                .append(":level:1\">").append(escape(row.get("store")))
                .append("</td><td>").append(escape(row.get("qty")))
                .append("</td><td>").append(escape(row.get("amount")))
                .append("</td></tr>");
        }
        return """
            <!doctype html>
            <html lang="zh-CN"><head><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:">
            <title>%s</title>
            <style>body{font-family:sans-serif;margin:24px}table{border-collapse:collapse}td,th{border:1px solid #ccc;padding:6px 10px}</style>
            </head><body>
            <h1>%s</h1><p>产物：%s，生成时间：%s</p>
            <table><thead><tr><th>门店</th><th>数量</th><th>金额</th></tr></thead><tbody>%s</tbody></table>
            <script>window.__REPORT__ = %s;</script>
            </body></html>
            """.formatted(escape(title), escape(title), escape(artifactId), now, body, json);
    }

    private static String toSafeJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value).replace("</", "<\\/");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
```

```java
// spike/src/main/java/com/cdagent/spike/report/DrillTokenService.java
package com.cdagent.spike.report;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

public final class DrillTokenService {

    public record Claims(String tenantId, String userId, String artifactId,
                         String dimension, String value, int level, Instant expiresAt) {}

    private final byte[] secret;

    public DrillTokenService(String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String mint(Claims claims) {
        String payload = String.join("|", claims.tenantId(), claims.userId(), claims.artifactId(),
            claims.dimension(), claims.value(), String.valueOf(claims.level()),
            String.valueOf(claims.expiresAt().getEpochSecond()));
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString((payload + "|" + hmac(payload)).getBytes(StandardCharsets.UTF_8));
    }

    public Claims verify(String token, Instant now) {
        String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        int last = decoded.lastIndexOf('|');
        if (last < 0) {
            throw new SecurityException("malformed token");
        }
        String payload = decoded.substring(0, last);
        String signature = decoded.substring(last + 1);
        if (!hmac(payload).equals(signature)) {
            throw new SecurityException("bad signature");
        }
        String[] parts = payload.split("\\|");
        if (parts.length != 7) {
            throw new SecurityException("malformed claims");
        }
        Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[6]));
        if (!now.isBefore(expiresAt)) {
            throw new SecurityException("expired token");
        }
        return new Claims(parts[0], parts[1], parts[2], parts[3], parts[4],
            Integer.parseInt(parts[5]), expiresAt);
    }

    public Claims verifyFor(String token, String tenantId, String userId, Instant now) {
        Claims claims = verify(token, now);
        if (!claims.tenantId().equals(tenantId) || !claims.userId().equals(userId)) {
            throw new SecurityException("scope mismatch");
        }
        return claims;
    }

    private String hmac(String payload) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            var bytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
```

- [ ] **Step 4: 运行并手工验收**

Run: `mvn -q -f spike/pom.xml test -Dtest=ReportHtmlRendererTest,DrillTokenServiceTest`
Expected: PASS。再把渲染结果保存为 `docs/p0/evidence/g4-sample.html`，断网用浏览器打开，确认：表格可见、无外部请求、点击单元格可读到 `data-drill`。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/report spike/src/test/java/com/cdagent/spike/report docs/p0/evidence/g4-sample.html
git commit -m "spike: verify self-contained drillable html and signed drill token"
```

---

### Task 8: G5 — DSH 编排能力探针

**Files:**
- Create: `spike/dsh/src/agent-runtime.ts`
- Create: `spike/dsh/src/fake-runtime.ts`
- Test: `spike/dsh/src/agent-runtime.test.ts`
- Create: `spike/dsh/src/dsh-conformance.md`

**Interfaces:**
- Consumes: Task 1 的 Node 工程。
- Produces: `AgentRuntime.startTurn(input): AsyncIterable<AgentEvent>`、`cancel(turnId)`、`resume(sessionId)` 的契约；`FakeAgentRuntime` 用于验证事件顺序与取消语义；`dsh-conformance.md` 记录对真实 DSH 的五项实测结果。

- [ ] **Step 1: 写失败测试**

```ts
// spike/dsh/src/agent-runtime.test.ts
import { describe, expect, it } from 'vitest';
import type { AgentEvent } from './agent-runtime.js';
import { FakeAgentRuntime } from './fake-runtime.js';

const input = {
  tenantId: 'tnt_001',
  userId: 'u_001',
  sessionId: 'ses_001',
  text: '昨天我这几家店卖得怎么样？',
  scope: { stores: ['S001'], categories: ['女装'] },
};

describe('agent runtime contract', () => {
  it('streams plan, tool, artifact and end in order', async () => {
    const runtime = new FakeAgentRuntime();
    const types: string[] = [];
    for await (const event of runtime.startTurn(input)) {
      types.push(event.type);
    }
    expect(types).toEqual([
      'turn.start',
      'plan.updated',
      'tool.start',
      'tool.result',
      'artifact.created',
      'turn.end',
    ]);
  });

  it('cancel prevents later tool events', async () => {
    const runtime = new FakeAgentRuntime();
    const events: string[] = [];
    for await (const event of runtime.startTurn(input)) {
      events.push(event.type);
      if (event.type === 'turn.start') {
        await runtime.cancel('trn_001');
      }
    }
    expect(events).toEqual(['turn.start', 'turn.end']);
  });

  it('caps steps and reports failed turn on overflow', async () => {
    const runtime = new FakeAgentRuntime({ maxSteps: 2, steps: 5 });
    const events: AgentEvent[] = [];
    for await (const event of runtime.startTurn(input)) {
      events.push(event);
    }
    const end = events[events.length - 1];
    expect(end.type).toBe('turn.end');
    if (end.type === 'turn.end') {
      expect(end.status).toBe('failed');
    }
  });
});
```

- [ ] **Step 2: 运行并确认失败**

Run: `npm --prefix spike/dsh test`
Expected: FAIL，`./fake-runtime.js` 不存在。

- [ ] **Step 3: 写契约与测试替身**

```ts
// spike/dsh/src/agent-runtime.ts
export type AgentEvent =
  | { type: 'turn.start'; turnId: string }
  | { type: 'message.delta'; text: string }
  | { type: 'plan.updated'; steps: Array<{ id: string; title: string; status: string }> }
  | { type: 'tool.start'; tool: string; argsSummary: string }
  | { type: 'tool.result'; tool: string; rows: number; durationMs: number; status: string }
  | { type: 'artifact.created'; artifactId: string; artifactType: string; title: string }
  | { type: 'turn.end'; status: 'ok' | 'cancelled' | 'failed' };

export interface TurnInput {
  tenantId: string;
  userId: string;
  sessionId: string;
  text: string;
  scope: unknown;
}

export interface AgentRuntime {
  startTurn(input: TurnInput): AsyncIterable<AgentEvent>;
  cancel(turnId: string): Promise<void>;
  resume(sessionId: string): Promise<void>;
}
```

```ts
// spike/dsh/src/fake-runtime.ts
import type { AgentEvent, AgentRuntime, TurnInput } from './agent-runtime.js';

export class FakeAgentRuntime implements AgentRuntime {
  private cancelled = new Set<string>();
  private readonly maxSteps: number;
  private readonly steps: number;

  constructor(options: { maxSteps?: number; steps?: number } = {}) {
    this.maxSteps = options.maxSteps ?? 12;
    this.steps = options.steps ?? 3;
  }

  async cancel(turnId: string): Promise<void> {
    this.cancelled.add(turnId);
  }

  async resume(_sessionId: string): Promise<void> {
    return;
  }

  async *startTurn(_input: TurnInput): AsyncIterable<AgentEvent> {
    const turnId = 'trn_001';
    yield { type: 'turn.start', turnId };

    if (this.steps > this.maxSteps) {
      yield { type: 'turn.end', status: 'failed' };
      return;
    }

    for (let i = 0; i < this.steps; i++) {
      if (this.cancelled.has(turnId)) {
        yield { type: 'turn.end', status: 'cancelled' };
        return;
      }
      yield { type: 'plan.updated', steps: [{ id: String(i + 1), title: `步骤${i + 1}`, status: 'running' }] };
      yield { type: 'tool.start', tool: 'erp.query', argsSummary: 'table=零售明细' };
      yield { type: 'tool.result', tool: 'erp.query', rows: 100, durationMs: 120, status: 'ok' };
    }

    yield { type: 'artifact.created', artifactId: 'art_001', artifactType: 'table', title: '销售汇总' };
    yield { type: 'turn.end', status: 'ok' };
  }
}
```

- [ ] **Step 4: 运行契约测试并执行 DSH 实测**

Run: `npm --prefix spike/dsh test`
Expected: PASS，3 个测试全绿。

然后按 `spike/dsh/src/dsh-conformance.md` 对真实 DSH 执行五项场景并记录版本、commit、结果：

```markdown
<!-- spike/dsh/src/dsh-conformance.md -->
# DSH 能力一致性清单

| 项 | 场景 | 通过标准 | DSH 版本/commit | 结果 | 证据 |
|---|---|---|---|---|---|
| 1 | 多轮工具调用（3 次） | 工具调用顺序正确，参数不被篡改 | | | |
| 2 | 流式输出 | 首 token 可观测，文本增量连续 | | | |
| 3 | 计划展示 | 前后端收到 plan.updated 且状态可更新 | | | |
| 4 | 取消 | 取消后不再产生工具调用与产物 | | | |
| 5 | 会话恢复 | 进程重启后能基于事件恢复上下文 | | | |

**扩展要求：** 关闭 DSH 默认 shell / 任意文件 / 任意网络能力；只保留 MCP 与受限本地技能。
**结论：** 五项全部通过才记 G5=PASS；任一项失败记 FAIL，并启动 `AgentRuntime` 替代方案评估。
```

- [ ] **Step 5: 提交**

```bash
git add spike/dsh
git commit -m "spike: define agent runtime contract and dsh conformance checklist"
```

---

### Task 9: G6 — RLS 隔离与审计哈希链探针

**Files:**
- Create: `spike/src/test/java/com/cdagent/spike/security/RlsProbeTest.java`
- Create: `spike/src/main/java/com/cdagent/spike/security/AuditChain.java`
- Test: `spike/src/test/java/com/cdagent/spike/security/AuditChainTest.java`

**Interfaces:**
- Consumes: Task 1 的 Testcontainers。
- Produces: RLS 证明：应用角色 `app_user` 在设置 `app.tenant_id` 后只能看到本租户行；`AuditChain.append(canonicalJson)` 返回含 `prevHash/hash` 的条目，`verify(entries)` 能检测任一字段被篡改。

- [ ] **Step 1: 写失败测试**

```java
// spike/src/test/java/com/cdagent/spike/security/RlsProbeTest.java
package com.cdagent.spike.security;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class RlsProbeTest {

    @Container
    static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("probe").withUsername("postgres").withPassword("postgres");

    @Test
    void appRoleOnlySeesItsTenantRows() throws Exception {
        try (var admin = DriverManager.getConnection(pg.getJdbcUrl(), "postgres", "postgres")) {
            var st = admin.createStatement();
            st.execute("create role app_user login password 'app' nosuperuser nobypassrls");
            st.execute("""
                create table probe_user(
                  id uuid primary key,
                  tenant_id uuid not null,
                  name text not null
                )
                """);
            st.execute("alter table probe_user enable row level security");
            st.execute("alter table probe_user force row level security");
            st.execute("""
                create policy tenant_isolation on probe_user
                using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
                """);
            st.execute("grant select on probe_user to app_user");
            st.execute("""
                insert into probe_user values
                ('00000000-0000-0000-0000-000000000001','11111111-1111-1111-1111-111111111111','A'),
                ('00000000-0000-0000-0000-000000000002','22222222-2222-2222-2222-222222222222','B')
                """);
        }

        try (var app = DriverManager.getConnection(pg.getJdbcUrl(), "app_user", "app")) {
            var st = app.createStatement();
            st.execute("set app.tenant_id = '11111111-1111-1111-1111-111111111111'");
            var rs = st.executeQuery("select name from probe_user");
            List<String> names = new ArrayList<>();
            while (rs.next()) {
                names.add(rs.getString(1));
            }
            assertEquals(List.of("A"), names);
        }

        try (var app = DriverManager.getConnection(pg.getJdbcUrl(), "app_user", "app")) {
            var st = app.createStatement();
            var rs = st.executeQuery("select count(*) from probe_user");
            rs.next();
            assertEquals(0, rs.getInt(1), "未设置 app.tenant_id 时必须返回空，而不是全量");
        }
    }
}
```

```java
// spike/src/test/java/com/cdagent/spike/security/AuditChainTest.java
package com.cdagent.spike.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AuditChainTest {

    @Test
    void detectsTamperedEntry() {
        var chain = new AuditChain();
        var e1 = chain.append("{\"action\":\"login\",\"user\":\"u1\"}");
        var e2 = chain.append("{\"action\":\"query\",\"rows\":10}");
        assertTrue(AuditChain.verify(List.of(e1, e2)));

        var tampered = new AuditChain.Entry(e2.prevHash(), "{\"action\":\"query\",\"rows\":99}", e2.hash());
        assertFalse(AuditChain.verify(List.of(e1, tampered)));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=RlsProbeTest,AuditChainTest`
Expected: FAIL，`AuditChain` 不存在（RLS 测试此时可能已可运行）。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/security/AuditChain.java
package com.cdagent.spike.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

public final class AuditChain {

    public record Entry(String prevHash, String payload, String hash) {}

    private String prevHash = "GENESIS";

    public Entry append(String canonicalJson) {
        String hash = sha256(prevHash + canonicalJson);
        var entry = new Entry(prevHash, canonicalJson, hash);
        prevHash = hash;
        return entry;
    }

    public static boolean verify(List<Entry> entries) {
        String expectedPrev = "GENESIS";
        for (Entry entry : entries) {
            if (!expectedPrev.equals(entry.prevHash())) {
                return false;
            }
            if (!sha256(entry.prevHash() + entry.payload()).equals(entry.hash())) {
                return false;
            }
            expectedPrev = entry.hash();
        }
        return true;
    }

    private static String sha256(String value) {
        try {
            var bytes = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
```

- [ ] **Step 4: 运行并确认通过**

Run: `mvn -q -f spike/pom.xml test -Dtest=RlsProbeTest,AuditChainTest`
Expected: PASS；RLS 用例证明“未设置租户上下文返回 0 行”，篡改用例证明哈希链可检测。

- [ ] **Step 5: 提交**

```bash
git add spike/src/test/java/com/cdagent/spike/security spike/src/main/java/com/cdagent/spike/security
git commit -m "spike: verify postgres rls isolation and audit hash chain"
```

---

### Task 10: G7 — Excel / HTML 模板填充探针

**Files:**
- Create: `spike/src/main/java/com/cdagent/spike/template/ExcelTemplateFiller.java`
- Create: `spike/src/main/java/com/cdagent/spike/template/HtmlTemplateFiller.java`
- Test: `spike/src/test/java/com/cdagent/spike/template/TemplateFillerTest.java`

**Interfaces:**
- Consumes: Task 1 的 POI 与 jsoup。
- Produces: `ExcelTemplateFiller.fill(byte[] template, Map<String,String> values)` 保留合并单元格与样式，只替换 `{{key}}`；`HtmlTemplateFiller.fill(String template, List<Map<String,String>> rows)` 克隆 `data-repeat="row"` 块并转义。

- [ ] **Step 1: 写失败测试**

```java
// spike/src/test/java/com/cdagent/spike/template/TemplateFillerTest.java
package com.cdagent.spike.template;

import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TemplateFillerTest {

    @Test
    void fillsExcelAndKeepsMergedRegionAndStyle() throws Exception {
        var wb = new XSSFWorkbook();
        var sheet = wb.createSheet("report");
        var title = sheet.createRow(0);
        title.createCell(0).setCellValue("门店周报");
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 1));

        var header = sheet.createRow(1);
        var headerCell = header.createCell(0);
        headerCell.setCellValue("门店");
        var font = wb.createFont();
        font.setBold(true);
        var style = wb.createCellStyle();
        style.setFont(font);
        headerCell.setCellStyle(style);

        var data = sheet.createRow(2);
        data.createCell(0).setCellValue("{{store}}");
        data.createCell(1).setCellValue("{{amount}}");

        var out = new ByteArrayOutputStream();
        wb.write(out);
        wb.close();

        byte[] filled = new ExcelTemplateFiller().fill(out.toByteArray(),
            Map.of("store", "S001", "amount", "1234.50"));

        try (var result = new XSSFWorkbook(new ByteArrayInputStream(filled))) {
            var resultSheet = result.getSheetAt(0);
            assertEquals("S001", resultSheet.getRow(2).getCell(0).getStringCellValue());
            assertEquals("1234.50", resultSheet.getRow(2).getCell(1).getStringCellValue());
            assertEquals(1, resultSheet.getMergedRegions().size());
            assertTrue(resultSheet.getRow(1).getCell(0).getCellStyle()
                .getFont().getBold(), "表头样式必须保留");
        }
    }

    @Test
    void fillsHtmlRepeatBlockAndEscapes() {
        String template = """
            <table><tbody>
            <tr data-repeat="row"><td>{{store}}</td><td>{{amount}}</td></tr>
            </tbody></table>
            """;

        String html = new HtmlTemplateFiller().fill(template, List.of(
            Map.of("store", "S001", "amount", "200"),
            Map.of("store", "<script>x</script>", "amount", "100")));

        var doc = Jsoup.parse(html);
        var trs = doc.select("tr");
        assertEquals(2, trs.size());
        assertEquals("S001", trs.get(0).child(0).text());
        assertFalse(doc.select("tr").get(1).html().contains("<script>"));
    }
}
```

- [ ] **Step 2: 运行并确认失败**

Run: `mvn -q -f spike/pom.xml test -Dtest=TemplateFillerTest`
Expected: FAIL，两个填充类不存在。

- [ ] **Step 3: 写最小实现**

```java
// spike/src/main/java/com/cdagent/spike/template/ExcelTemplateFiller.java
package com.cdagent.spike.template;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

public final class ExcelTemplateFiller {

    public byte[] fill(byte[] template, Map<String, String> values) {
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(template));
             var out = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheetAt(0);
            for (var row : sheet) {
                for (var cell : row) {
                    if (cell.getCellType() != org.apache.poi.ss.usermodel.CellType.STRING) {
                        continue;
                    }
                    String text = cell.getStringCellValue();
                    for (var entry : values.entrySet()) {
                        text = text.replace("{{" + entry.getKey() + "}}", entry.getValue());
                    }
                    cell.setCellValue(text);
                }
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("excel template fill failed", e);
        }
    }
}
```

```java
// spike/src/main/java/com/cdagent/spike/template/HtmlTemplateFiller.java
package com.cdagent.spike.template;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.util.List;
import java.util.Map;

public final class HtmlTemplateFiller {

    public String fill(String template, List<Map<String, String>> rows) {
        Document doc = Jsoup.parseBodyFragment(template);
        Element repeat = doc.selectFirst("[data-repeat=row]");
        if (repeat == null) {
            return doc.body().html();
        }
        Element parent = repeat.parent();
        int index = repeat.elementSiblingIndex();
        repeat.remove();

        for (Map<String, String> row : rows) {
            Element clone = repeat.clone();
            clone.removeAttr("data-repeat");
            for (var entry : row.entrySet()) {
                clone.html(clone.html().replace("{{" + entry.getKey() + "}}", escape(entry.getValue())));
            }
            parent.insertChildren(index++, List.of(clone));
        }
        return doc.body().html();
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
```

- [ ] **Step 4: 运行并确认通过**

Run: `mvn -q -f spike/pom.xml test -Dtest=TemplateFillerTest`
Expected: PASS；Excel 占位符被替换、合并单元格与粗体样式保留；HTML 循环块克隆且脚本被转义。

- [ ] **Step 5: 提交**

```bash
git add spike/src/main/java/com/cdagent/spike/template spike/src/test/java/com/cdagent/spike/template
git commit -m "spike: verify excel and html template filling"
```

---

### Task 11: P0 报告与 Go/No-Go 评审

**Files:**
- Create: `docs/p0/P0-验证报告.md`
- Create: `docs/p0/evidence/index.md`

**Interfaces:**
- Consumes: Task 0–10 的全部证据。
- Produces: 一份可供产品负责人签字的 P0 报告；结论分 `GO`、`CONDITIONAL GO`、`NO-GO`。

- [ ] **Step 1: 汇总证据索引**

```markdown
<!-- docs/p0/evidence/index.md -->
# P0 证据索引

| 门 | 证据文件 | 结论 | 备注 |
|---|---|---|---|
| 环境 | `env-report.txt` | | |
| G1 | `g1-real.json`、`g1-readme.md` | | 真实环境未到位记 BLOCKED |
| G2 | `g2-benchmark.txt` | | |
| G3 | `g3-reconciliation.md` | | 需客户签字 |
| G4 | `g4-sample.html` | | 需断网打开验证 |
| G5 | `../spike/dsh/src/dsh-conformance.md` | | 需记录 DSH 版本/commit |
| G6 | Maven 测试输出 | | RLS + 哈希链 |
| G7 | Maven 测试输出 | | Excel + HTML |
```

- [ ] **Step 2: 写 P0 报告**

```markdown
<!-- docs/p0/P0-验证报告.md -->
# CDAgent P0 验证报告

| 项 | 内容 |
|---|---|
| 验证日期 | 2026-12-08 |
| 验证范围 | G1–G7 |
| 结论 | GO / CONDITIONAL GO / NO-GO |

## 1. 门禁结果

| 门 | 结论 | 证据 | 未通过原因/外部依赖 |
|---|---|---|---|
| G1 真实 Bos | | | |
| G2 本地汇总 | | | |
| G3 指标对账 | | | |
| G4 HTML 下钻 | | | |
| G5 DSH 编排 | | | |
| G6 RLS + 审计 | | | |
| G7 模板填充 | | | |

## 2. 实测数据

| 项 | 实测值 |
|---|---|
| 200k 行聚合耗时 | |
| 内存峰值（-Xmx512m） | |
| Bos 单页行数/分页上限 | |
| 真实环境首查延迟 | |
| DSH 版本/commit | |

## 3. 决策规则

- 全部 PASS → **GO**，进入 S1。
- 存在 FAIL → **NO-GO** 对应范围，修复后重跑；不得跳过。
- 仅外部环境导致的 BLOCKED → **CONDITIONAL GO**：可做不依赖环境的 S1 基线，但不承诺演示日期。

## 4. 签字

产品负责人：____________  日期：____________
技术负责人：____________  日期：____________
```

- [ ] **Step 3: 运行全部探针并填表**

Run:
```bash
mvn -q -f spike/pom.xml test
npm --prefix spike/dsh test
```
Expected: 全部 PASS；把每个门的证据路径与结论填入报告。BLOCKED 项写明最晚决策日与责任人。

- [ ] **Step 4: 评审并打标签**

评审会逐项核对证据，不接受口头结论。结论为 GO 或 CONDITIONAL GO 后：

```bash
git add docs/p0
git commit -m "spike: publish p0 verification report"
git tag p0-gate-2026-12-08
```

- [ ] **Step 5: 进入 S1 的前置检查**

- [ ] GO 或 CONDITIONAL GO 已签字。
- [ ] 所有 FAIL 已有修复任务与重跑记录。
- [ ] DSH 版本/commit 已锁定，退出计划已评审。
- [ ] S1 的任务级计划已按本格式写好，并通过自检（规格覆盖、无占位符、类型一致）。

---

## 附：命令速查

```bash
# Java 探针
mvn -q -f spike/pom.xml test
mvn -q -f spike/pom.xml test -Dtest=BosQueryPagerTest
mvn -q -f spike/pom.xml exec:java -Dexec.mainClass=com.cdagent.spike.bos.BosProbeMain

# Node 探针
npm --prefix spike/dsh install
npm --prefix spike/dsh test

# 环境
powershell -ExecutionPolicy Bypass -File infra/scripts/check-env.ps1
```
