package com.cdagent.dictionary;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantTransaction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 从 Bos resthome 抓取结果 JSON 导入字典。
 *
 * <p>用法：{@code DictionaryImportMain --file <path> --tenant <uuid> --version <v> [--actor <uuid>]}。
 * 数据库连接只从环境变量 CDAGENT_DB_URL/CDAGENT_DB_USERNAME/CDAGENT_DB_PASSWORD 读取，
 * 本类不会输出连接串或凭据。</p>
 */
public final class DictionaryImportMain {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private DictionaryImportMain() {
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = parse(args);
        Path file = Path.of(required(options, "file"));
        UUID tenantId = UUID.fromString(required(options, "tenant"));
        String version = required(options, "version");
        UUID actorId = options.containsKey("actor") ? UUID.fromString(options.get("actor")) : null;

        String url = requiredEnv("CDAGENT_DB_URL");
        String username = requiredEnv("CDAGENT_DB_USERNAME");
        String password = requiredEnv("CDAGENT_DB_PASSWORD");

        DictionaryBundle bundle = readBundle(file, version);
        DataSource dataSource = new DriverManagerDataSource(url, username, password);
        JdbcClient jdbc = JdbcClient.create(dataSource);
        TenantTransaction tenantTransaction = new TenantTransaction(
            new DataSourceTransactionManager(dataSource), jdbc);
        AuditWriter auditWriter = new AuditWriter(jdbc, tenantTransaction);
        DictionaryService service = new DictionaryService(
            new DictionaryRepository(jdbc), tenantTransaction, auditWriter);

        DictionaryVersion imported = service.importVersion(tenantId, actorId, bundle);
        System.out.printf(Locale.ROOT,
            "imported version=%s tables=%d fields=%d failed=%d%n",
            imported.version(), imported.tableCount(), imported.fieldCount(), imported.failedTableCount());
    }

    public static DictionaryBundle readBundle(Path file, String version) throws Exception {
        JsonNode root = MAPPER.readTree(Files.readAllBytes(file));
        Map<Integer, JsonNode> details = new LinkedHashMap<>();
        for (JsonNode table : root.path("tables")) {
            details.put(table.path("tableId").asInt(), table);
        }
        Map<Integer, String> failures = new LinkedHashMap<>();
        for (JsonNode failure : root.path("failures")) {
            failures.put(failure.path("tableId").asInt(), failure.path("error").asText("failed"));
        }

        List<DictionaryBundle.TableEntry> tables = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (JsonNode index : root.path("tablesIndex")) {
            int tableId = index.path("tableId").asInt();
            if (!seen.add(tableId)) {
                continue;
            }
            JsonNode detail = details.get(tableId);
            String idName = index.path("idName").asText("");
            String tableCode = index.path("tableCode").asText("");
            String tableName = cleanTableName(idName);
            List<DictionaryBundle.FieldEntry> fields = new ArrayList<>();
            String metaText = null;
            String status = detail == null ? "failed" : "ok";
            String error = detail == null ? failures.getOrDefault(tableId, "detail page unavailable") : null;
            if (detail != null) {
                metaText = detail.path("metaText").asText(null);
                fields = readFields(detail);
            }
            tables.add(new DictionaryBundle.TableEntry(
                tableId, tableCode, tableName, index.path("subsystem").asText(null),
                index.path("category").asText(null), metaText, status, error, fields));
        }
        String source = "Bos resthome.jsp; capturedAt=" + root.path("capturedAt").asText("unknown");
        return new DictionaryBundle(version, source, tables);
    }

    private static List<DictionaryBundle.FieldEntry> readFields(JsonNode detail) {
        Map<String, DictionaryBundle.FieldEntry> fields = new LinkedHashMap<>();
        for (JsonNode section : detail.path("sections")) {
            String sectionTitle = section.path("title").asText("检索用字段");
            for (JsonNode row : section.path("rows")) {
                if (row.size() < 2) {
                    continue;
                }
                String fieldCode = row.get(0).asText("").trim();
                if (fieldCode.isEmpty() || fieldCode.startsWith("JSON") || !fieldCode.matches("^[A-Za-z0-9_].*")) {
                    continue;
                }
                String normalised = DictionaryBundle.normalizeFieldCode(fieldCode);
                String description = text(row, 1);
                String dataType = text(row, 2);
                String defaultValue = text(row, 3);
                String relatedTable = text(row, 4);
                String remark = text(row, 5);
                var field = new DictionaryBundle.FieldEntry(
                    sectionTitle, normalised, description, dataType, defaultValue, relatedTable,
                    remark, isSensitive(normalised, description, remark), isCost(normalised, description, remark));
                fields.put(sectionTitle + "|" + normalised, field);
            }
        }
        return new ArrayList<>(fields.values());
    }

    private static boolean isSensitive(String code, String description, String remark) {
        String text = (code + " " + nullable(description) + " " + nullable(remark)).toUpperCase(Locale.ROOT);
        return text.matches(".*(PASSWORD|PASSWD|SECRET|TOKEN|CREDENTIAL).*")
            || containsAny(text, "密码", "密钥", "令牌");
    }

    private static boolean isCost(String code, String description, String remark) {
        String text = (code + " " + nullable(description) + " " + nullable(remark)).toUpperCase(Locale.ROOT);
        return text.matches(".*(COST|PURCHASE.?PRICE|IN.?PRICE).*")
            || containsAny(text, "成本", "进价");
    }

    private static boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static String cleanTableName(String idName) {
        if (idName == null) {
            return null;
        }
        return idName.replaceFirst("^\\d+", "").trim();
    }

    private static String text(JsonNode row, int index) {
        return index < row.size() ? row.get(index).asText("") : "";
    }

    private static String nullable(String value) {
        return value == null ? "" : value;
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--") && i + 1 < args.length) {
                options.put(arg.substring(2), args[++i]);
            }
        }
        return options;
    }

    private static String required(Map<String, String> options, String key) {
        String value = options.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing --" + key);
        }
        return value;
    }

    private static String requiredEnv(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing environment variable " + key);
        }
        return value;
    }
}
