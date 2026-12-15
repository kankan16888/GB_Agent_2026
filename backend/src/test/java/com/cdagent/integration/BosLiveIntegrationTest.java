package com.cdagent.integration;

import com.cdagent.aggregate.AggregationEngine;
import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.AggregationResult;
import com.cdagent.aggregate.ErpRowSource;
import com.cdagent.aggregate.RowNormalizer;
import com.cdagent.config.AppProperties;
import com.cdagent.dictionary.DictionaryService;
import com.cdagent.dictionary.FieldDictionary;
import com.cdagent.erp.ErpConnectionRepository;
import com.cdagent.erp.SecretCipher;
import com.cdagent.erp.bos.BosConnector;
import com.cdagent.erp.bos.BosQueryExpression;
import com.cdagent.mcp.ErpTools;
import com.cdagent.mcp.ToolDefinition;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.scope.ScopeGuard;
import com.cdagent.toolgateway.ScopeInjector;
import com.cdagent.toolgateway.ToolContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 Bos 联调（环境变量门控）：T3 查询语义、T4 范围注入（不含数据库/审计）、T6 本地汇总。
 *
 * <p>需要 BOS_BASE_URL、BOS_APPKEY、BOS_APPSECRET、BOS_ENVELOPE（默认 v08）。
 * 未设置环境变量时整类跳过；证据输出只打印主机脱敏后的计数与状态，不含密钥。</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "BOS_BASE_URL", matches = ".+")
class BosLiveIntegrationTest {

    private static final String ITEM_TABLE = "M_RETAILITEM";
    private static final String HEADER_TABLE = "M_RETAIL";
    private static final String STORE = "318";
    private static final String METRIC_VERSION = "2026.12-provisional";
    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final List<String> ITEM_COLUMNS = List.of(
        "M_RETAIL_ID;C_STORE_ID", "M_PRODUCT_ID;M_DIM1_ID", "M_RETAIL_ID;BILLDATE",
        "M_RETAIL_ID;RETAILBILLTYPE", "QTY", "TOT_AMT_LIST", "TOT_AMT_ACTUAL",
        "ISACTIVE", "M_RETAIL_ID");
    private BosConnector connector;
    private ErpTools tools;
    private ScopeInjector scopeInjector;

    @BeforeAll
    void setUp() {
        String baseUrl = env("BOS_BASE_URL");
        String appkey = env("BOS_APPKEY");
        String appSecret = env("BOS_APPSECRET");
        String envelope = System.getenv().getOrDefault("BOS_ENVELOPE", "v08");
        String host = URI.create(baseUrl).getHost();
        connector = new BosConnector(baseUrl, appkey, appSecret, envelope, 500,
            Duration.ofSeconds(60), 240, List.of(host));

        SecretCipher cipher = new SecretCipher("0123456789abcdef0123456789abcdef");
        AppProperties properties = new AppProperties(null, null, null, null,
            new AppProperties.Erp("0123456789abcdef0123456789abcdef", List.of(host)));
        tools = new ErpTools(new StubConnectionRepository(baseUrl, appkey, envelope,
            cipher.encrypt(appSecret)), cipher, new StubDictionaryService(), null, properties, null);
        scopeInjector = new ScopeInjector(new StubDictionaryService(), new ScopeGuard());
        System.out.println("[live] host=" + host + " envelope=" + envelope);
    }

    @Test
    void pingSucceeds() {
        BosConnector.BosPing ping = connector.ping();

        assertTrue(ping.ok());
        System.out.println("[live] ping latency_ms=" + ping.latencyMs());
    }

    @Test
    void storeFilterReducesRealRowCount() {
        int all = connector.count(query(HEADER_TABLE, List.of("ID"), null));
        int scoped = connector.count(query(HEADER_TABLE, List.of("ID"),
            BosQueryExpression.build(Map.of("C_STORE_ID", STORE), HEADER_TABLE,
                Map.of("C_STORE_ID", "C_STORE_ID"))));

        assertTrue(all > 0, "real table must not be empty");
        assertTrue(scoped < all, "store filter must reduce rows: all=" + all + " scoped=" + scoped);
        System.out.println("[live] M_RETAIL count all=" + all + " store_" + STORE + "=" + scoped);
    }

    @Test
    void erpQueryHandlerReturnsStoreAndCategoryScopedRows() {
        String category = firstCategoryOfStore();
        assertNotNull(category, "store must have at least one retail item");

        ToolContext context = context(List.of(STORE), List.of(category));
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("table", ITEM_TABLE);
        args.put("columns", ITEM_COLUMNS);
        args.put("page_size", 20);

        ScopeInjector.Decision decision = scopeInjector.inject(context, "erp.query", args);
        Map<?, ?> filters = (Map<?, ?>) decision.args().get("filters");
        assertEquals(STORE, filters.get("M_RETAIL_ID;C_STORE_ID"));
        assertEquals(category, filters.get("M_PRODUCT_ID;M_DIM1_ID"));

        Map<String, Object> data = invokeQuery(decision.args(), context);
        List<Map<String, Object>> rows = rows(data);
        assertFalse(rows.isEmpty(), "scoped query must return rows");
        for (Map<String, Object> row : rows) {
            assertEquals(STORE, String.valueOf(row.get("M_RETAIL_ID;C_STORE_ID")));
            assertEquals(category, String.valueOf(row.get("M_PRODUCT_ID;M_DIM1_ID")));
        }
        int invalid = invalidRows(rows);
        assertTrue(rows.size() > invalid, "at least one real row must be normalizable");
        System.out.println("[live] erp.query rows=" + rows.size()
            + " invalid=" + invalid + " total_rows=" + data.get("total_rows")
            + " category=" + category);
    }

    @Test
    void scopeInjectorRejectsCategoryOutsideSessionScope() {
        String category = firstCategoryOfStore();
        ToolContext context = context(List.of(STORE), List.of(category));
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("table", ITEM_TABLE);
        args.put("columns", ITEM_COLUMNS);
        args.put("filters", Map.of("M_PRODUCT_ID;M_DIM1_ID", "999999"));

        org.junit.jupiter.api.Assertions.assertThrows(
            com.cdagent.scope.ScopeViolationException.class,
            () -> scopeInjector.inject(context, "erp.query", args));
    }

    @Test
    void localAggregationReconcilesOverRealRows() {
        String category = firstCategoryOfStore();
        ToolContext context = context(List.of(STORE), List.of(category));
        ScopeContext scope = context.scope();

        java.util.concurrent.atomic.AtomicReference<List<Map<String, Object>>> fetched =
            new java.util.concurrent.atomic.AtomicReference<>(List.of());
        ErpRowSource source = request -> {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("table", ITEM_TABLE);
            args.put("columns", ITEM_COLUMNS);
            args.put("filters", Map.of(
                "M_RETAIL_ID;C_STORE_ID", STORE,
                "M_PRODUCT_ID;M_DIM1_ID", category));
            args.put("page_size", 500);
            args.put("offset", 0);
            Map<String, Object> data = invokeQuery(args, context);
            List<Map<String, Object>> rows = rows(data);
            fetched.set(rows);
            return new ErpRowSource.RowBatch(rows, Boolean.TRUE.equals(data.get("has_more")),
                false, java.time.OffsetDateTime.now(), "");
        };

        AggregationResult result = new AggregationEngine().aggregate(
            new AggregationRequest(context, ITEM_TABLE, retailMetrics(), null, null, 500), source);

        assertTrue(result.includedRows() > 0, "aggregation must include real retail rows");
        assertEquals(result.includedRows(), result.total().rows());

        BigDecimal[] expected = expectedTotals(fetched.get(), scope);
        assertDecimal(expected[0], metric(result, "retail_quantity"));
        assertDecimal(expected[1], metric(result, "retail_amount"));
        assertDecimal(expected[2], metric(result, "tag_amount"));

        System.out.println("[live] aggregate source_rows=" + result.sourceRows()
            + " included=" + result.includedRows() + " invalid=" + result.invalidRows()
            + " caliber_filtered=" + result.caliberFilteredRows()
            + " qty=" + metric(result, "retail_quantity").toPlainString()
            + " amount=" + metric(result, "retail_amount").toPlainString()
            + " tag=" + metric(result, "tag_amount").toPlainString()
            + " truncated=" + result.truncated());
    }

    private String firstCategoryOfStore() {
        BosConnector.BosPageResult page = connector.queryPage(query(ITEM_TABLE,
            List.of("M_PRODUCT_ID;M_DIM1_ID"),
            BosQueryExpression.build(Map.of("M_RETAIL_ID;C_STORE_ID", STORE), ITEM_TABLE,
                Map.of("M_RETAIL_ID", "M_RETAIL_ID"))), 0, 1);
        if (page.rows().isEmpty()) {
            return null;
        }
        Object value = page.rows().get(0).get("M_PRODUCT_ID;M_DIM1_ID");
        return value == null ? null : String.valueOf(value);
    }

    private Map<String, Object> invokeQuery(Map<String, Object> args, ToolContext context) {
        ToolDefinition.ToolHandler handler = tools.handlers().get("erp.query");
        assertNotNull(handler);
        Object result = handler.invoke(args, context);
        assertTrue(result instanceof Map<?, ?>);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result;
        return data;
    }

    private static List<Map<String, Object>> rows(Map<String, Object> data) {
        List<Map<String, Object>> rows = new ArrayList<>();
        if (data.get("rows") instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    map.forEach((key, value) -> row.put(String.valueOf(key), value));
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    private static int invalidRows(List<Map<String, Object>> rows) {
        RowNormalizer normalizer = new RowNormalizer();
        int invalid = 0;
        for (Map<String, Object> row : rows) {
            if (!normalizer.normalize(row).valid()) {
                invalid++;
            }
        }
        return invalid;
    }

    /**
     * 独立按规范化 + 口径规则重算，作为引擎合计的对照。
     */
    private static BigDecimal[] expectedTotals(List<Map<String, Object>> rows, ScopeContext scope) {
        RowNormalizer normalizer = new RowNormalizer();
        BigDecimal quantity = BigDecimal.ZERO;
        BigDecimal amount = BigDecimal.ZERO;
        BigDecimal tag = BigDecimal.ZERO;
        for (Map<String, Object> raw : rows) {
            RowNormalizer.Outcome outcome = normalizer.normalize(raw);
            if (!outcome.valid()) {
                continue;
            }
            RowNormalizer.NormalizedRow row = outcome.row();
            if (!scope.stores().contains(row.store()) || !scope.categories().contains(row.category())) {
                continue;
            }
            if (!row.active() || (row.type() != 1 && row.type() != 2)) {
                continue;
            }
            BigDecimal sign = row.type() == 2 ? BigDecimal.valueOf(-1) : BigDecimal.ONE;
            quantity = quantity.add(row.quantity().multiply(sign));
            amount = amount.add(row.actualAmount().multiply(sign));
            tag = tag.add(row.listAmount());
        }
        return new BigDecimal[]{
            quantity.setScale(0, java.math.RoundingMode.HALF_UP),
            amount.setScale(2, java.math.RoundingMode.HALF_UP),
            tag.setScale(2, java.math.RoundingMode.HALF_UP)};
    }

    private static BigDecimal metric(AggregationResult result, String code) {
        BigDecimal value = result.total().metrics().get(code);
        assertNotNull(value, "metric " + code + " must be present");
        return value;
    }

    private static void assertDecimal(BigDecimal expected, BigDecimal actual) {
        assertEquals(0, expected.compareTo(actual),
            "expected " + expected.toPlainString() + " but was " + actual.toPlainString());
    }

    private static ToolContext context(List<String> stores, List<String> categories) {
        Instant now = Instant.now();
        ScopeContext scope = new ScopeContext(TENANT, USER, stores, categories, Map.of(),
            now, now.plusSeconds(3600), "live");
        return new ToolContext(TENANT, USER, Set.of("analyst"), scope, "live-trace");
    }

    private static BosConnector.BosQuery query(String table, List<String> columns,
                                               Map<String, Object> expression) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("table", table);
        params.put("columns", columns);
        if (expression != null) {
            params.put("params", expression);
        }
        return new BosConnector.BosQuery(params);
    }

    private static List<MetricDefinition> retailMetrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), TENANT, code, name, List.of(), "live",
            "live", Map.of(), List.of("day", "store", "category"), List.of(), List.of(),
            unit, precision, unit.equals("amount") ? "CNY" : null, "待定", METRIC_VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "live");
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("missing environment variable " + name);
        }
        return value;
    }

    private static final class StubConnectionRepository extends ErpConnectionRepository {

        private final ErpConnectionView view;
        private final byte[] ciphertext;

        StubConnectionRepository(String baseUrl, String appkey, String envelope, byte[] ciphertext) {
            super(null, null);
            this.view = new ErpConnectionView(UUID.randomUUID(), "live", baseUrl, appkey, envelope,
                null, null, 500, 60_000, 240, "live", "connected", null, null);
            this.ciphertext = ciphertext;
        }

        @Override
        public Optional<ErpConnectionView> find() {
            return Optional.of(view);
        }

        @Override
        public Optional<byte[]> findSecretCiphertext() {
            return Optional.of(ciphertext);
        }
    }

    private static final class StubDictionaryService extends DictionaryService {

        StubDictionaryService() {
            super(null, null, null);
        }

        @Override
        public List<FieldDictionary> fields(UUID tenantId, String tableCode) {
            String table = tableCode == null ? "" : tableCode.toUpperCase(java.util.Locale.ROOT);
            List<String> codes = switch (table) {
                case ITEM_TABLE -> List.of("ID", "M_RETAIL_ID", "M_PRODUCT_ID", "QTY",
                    "TOT_AMT_LIST", "TOT_AMT_ACTUAL", "ISACTIVE");
                case HEADER_TABLE -> List.of("ID", "C_STORE_ID", "BILLDATE", "RETAILBILLTYPE",
                    "TOT_AMT_LIST", "TOT_AMT_ACTUAL", "ISACTIVE");
                default -> List.of();
            };
            return codes.stream()
                .map(code -> new FieldDictionary(UUID.randomUUID(), TENANT, UUID.randomUUID(),
                    UUID.randomUUID(), "live", code, code, "字符串", "", "", "", false, false))
                .collect(Collectors.toCollection(ArrayList::new));
        }
    }
}
