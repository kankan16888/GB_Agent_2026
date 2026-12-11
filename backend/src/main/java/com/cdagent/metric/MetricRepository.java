package com.cdagent.metric;

import com.cdagent.tenant.TenantTransaction;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 指标口径仓储：所有查询经 TenantTransaction 设置租户上下文；写入只允许新增版本。
 */
@Repository
public class MetricRepository {

    private static final String SELECT = """
        select id, tenant_id, code, name, aliases, definition, formula, source, grain, filters,
               exclusions, unit, precision, currency, owner, version, effective_from, reconciliation, notes
        from metric_definition
        where tenant_id = :tenant
        """;

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final ObjectMapper objectMapper;

    public MetricRepository(JdbcClient jdbc, TenantTransaction tenantTransaction, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.objectMapper = objectMapper;
    }

    public List<MetricDefinition> findAll(UUID tenantId) {
        return tenantTransaction.execute(tenantId, () -> jdbc.sql(SELECT + " order by code, version")
            .param("tenant", tenantId)
            .query(this::map)
            .list());
    }

    public List<MetricDefinition> findByVersion(UUID tenantId, String version) {
        return tenantTransaction.execute(tenantId, () -> jdbc.sql(SELECT + " and version = :version order by code")
            .param("tenant", tenantId)
            .param("version", version)
            .query(this::map)
            .list());
    }

    public void insert(MetricDefinition metric) {
        tenantTransaction.execute(metric.tenantId(), () -> {
            jdbc.sql("""
                    insert into metric_definition
                      (id, tenant_id, code, name, aliases, definition, formula, source, grain, filters,
                       exclusions, unit, precision, currency, owner, version, effective_from, reconciliation, notes)
                    values
                      (:id, :tenant, :code, :name, cast(:aliases as text[]), :definition, :formula,
                       cast(:source as jsonb), cast(:grain as text[]), cast(:filters as text[]),
                       cast(:exclusions as text[]), :unit, :precision, :currency, :owner, :version,
                       :effectiveFrom, :reconciliation, :notes)
                    """)
                .param("id", metric.id())
                .param("tenant", metric.tenantId())
                .param("code", metric.code())
                .param("name", metric.name())
                .param("aliases", arrayLiteral(metric.aliases()))
                .param("definition", metric.definition())
                .param("formula", metric.formula())
                .param("source", sourceJson(metric.source()))
                .param("grain", arrayLiteral(metric.grain()))
                .param("filters", arrayLiteral(metric.filters()))
                .param("exclusions", arrayLiteral(metric.exclusions()))
                .param("unit", metric.unit())
                .param("precision", metric.precision())
                .param("currency", metric.currency())
                .param("owner", metric.owner())
                .param("version", metric.version())
                .param("effectiveFrom", metric.effectiveFrom())
                .param("reconciliation", metric.reconciliation())
                .param("notes", metric.notes())
                .update();
            return null;
        });
    }

    private MetricDefinition map(ResultSet rs, int rowNum) throws SQLException {
        return new MetricDefinition(
            rs.getObject("id", UUID.class),
            rs.getObject("tenant_id", UUID.class),
            rs.getString("code"),
            rs.getString("name"),
            strings(rs.getArray("aliases")),
            rs.getString("definition"),
            rs.getString("formula"),
            sourceMap(rs.getString("source")),
            strings(rs.getArray("grain")),
            strings(rs.getArray("filters")),
            strings(rs.getArray("exclusions")),
            rs.getString("unit"),
            rs.getInt("precision"),
            rs.getString("currency"),
            rs.getString("owner"),
            rs.getString("version"),
            rs.getObject("effective_from", LocalDate.class),
            rs.getString("reconciliation"),
            rs.getString("notes"));
    }

    private Map<String, String> sourceMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() {
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("metric source must be a string map", e);
        }
    }

    private String sourceJson(Map<String, String> source) {
        try {
            return objectMapper.writeValueAsString(source == null ? Map.of() : source);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("metric source cannot be serialized", e);
        }
    }

    private static List<String> strings(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object value = array.getArray();
        if (value instanceof String[] values) {
            return List.of(values);
        }
        return List.of();
    }

    private static String arrayLiteral(List<String> values) {
        if (values == null || values.isEmpty()) {
            return "{}";
        }
        return values.stream()
            .map(value -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"")
            .collect(Collectors.joining(",", "{", "}"));
    }
}
