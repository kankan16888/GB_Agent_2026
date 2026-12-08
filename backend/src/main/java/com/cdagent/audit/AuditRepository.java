package com.cdagent.audit;

import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class AuditRepository {

    private static final String COLUMNS = """
        audit_id, tenant_id, user_id, action, object_type, object_id, result, ip, user_agent,
        trace_id, detail::text as detail, occurred_at, prev_hash, payload_hash, chain_hash
        """;

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public AuditRepository(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    public List<AuditEvent> listEvents(UUID tenantId) {
        return tenantTransaction.execute(tenantId, () -> jdbc.sql(
                "select " + COLUMNS + " from audit.audit_events where tenant_id = :tenant order by audit_id asc")
            .param("tenant", tenantId)
            .query(AuditRepository::map)
            .list());
    }

    public AuditPage query(UUID tenantId, int page, int size, String action, Instant from, Instant to) {
        return tenantTransaction.execute(tenantId, () -> {
            StringBuilder sql = new StringBuilder("select " + COLUMNS + " from audit.audit_events where tenant_id = :tenant");
            StringBuilder countSql = new StringBuilder("select count(*) from audit.audit_events where tenant_id = :tenant");
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("tenant", tenantId);

            if (action != null && !action.isBlank()) {
                sql.append(" and action = :action");
                countSql.append(" and action = :action");
                params.put("action", action);
            }
            if (from != null) {
                sql.append(" and occurred_at >= :fromTs");
                countSql.append(" and occurred_at >= :fromTs");
                params.put("fromTs", from.atOffset(ZoneOffset.UTC));
            }
            if (to != null) {
                sql.append(" and occurred_at <= :toTs");
                countSql.append(" and occurred_at <= :toTs");
                params.put("toTs", to.atOffset(ZoneOffset.UTC));
            }

            sql.append(" order by audit_id desc limit :size offset :offset");
            Map<String, Object> pageParams = new LinkedHashMap<>(params);
            pageParams.put("size", size);
            pageParams.put("offset", (long) page * size);

            List<AuditEvent> items = jdbc.sql(sql.toString()).params(pageParams).query(AuditRepository::map).list();
            long total = jdbc.sql(countSql.toString()).params(params).query(Long.class).single();
            return new AuditPage(items, page, size, total);
        });
    }

    static AuditEvent map(ResultSet rs, int rowNum) throws SQLException {
        return new AuditEvent(
            rs.getLong("audit_id"),
            rs.getObject("tenant_id", UUID.class),
            rs.getObject("user_id", UUID.class),
            rs.getString("action"),
            rs.getString("object_type"),
            rs.getString("object_id"),
            rs.getString("result"),
            rs.getString("ip"),
            rs.getString("user_agent"),
            rs.getString("trace_id"),
            rs.getString("detail"),
            rs.getObject("occurred_at", OffsetDateTime.class),
            rs.getString("prev_hash"),
            rs.getString("payload_hash"),
            rs.getString("chain_hash"));
    }

    public record AuditPage(List<AuditEvent> items, int page, int size, long total) {
        public AuditPage {
            items = new ArrayList<>(items);
        }
    }
}
