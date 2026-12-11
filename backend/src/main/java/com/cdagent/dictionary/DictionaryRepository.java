package com.cdagent.dictionary;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class DictionaryRepository {

    private final JdbcClient jdbc;

    public DictionaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<DictionaryVersion> findActive(UUID tenantId) {
        return jdbc.sql("""
                select id, tenant_id, version, status, source, table_count, field_count,
                       failed_table_count, imported_by, imported_at
                from dictionary_version
                where tenant_id = :tenant and status = 'active'
                """)
            .param("tenant", tenantId)
            .query(this::mapVersion)
            .optional();
    }

    public Optional<DictionaryVersion> findVersion(UUID tenantId, String version) {
        return jdbc.sql("""
                select id, tenant_id, version, status, source, table_count, field_count,
                       failed_table_count, imported_by, imported_at
                from dictionary_version
                where tenant_id = :tenant and version = :version
                """)
            .param("tenant", tenantId)
            .param("version", version)
            .query(this::mapVersion)
            .optional();
    }

    public void deactivateAll(UUID tenantId) {
        jdbc.sql("update dictionary_version set status = 'inactive' where tenant_id = :tenant and status = 'active'")
            .param("tenant", tenantId)
            .update();
    }

    public void insertVersion(DictionaryVersion version) {
        jdbc.sql("""
                insert into dictionary_version
                  (id, tenant_id, version, status, source, table_count, field_count,
                   failed_table_count, imported_by)
                values
                  (:id, :tenant, :version, :status, :source, :tableCount, :fieldCount,
                   :failedCount, :importedBy)
                """)
            .param("id", version.id())
            .param("tenant", version.tenantId())
            .param("version", version.version())
            .param("status", version.status())
            .param("source", version.source())
            .param("tableCount", version.tableCount())
            .param("fieldCount", version.fieldCount())
            .param("failedCount", version.failedTableCount())
            .param("importedBy", version.importedBy())
            .update();
    }

    public void activate(UUID tenantId, UUID versionId) {
        jdbc.sql("update dictionary_version set status = 'active' where tenant_id = :tenant and id = :id")
            .param("tenant", tenantId)
            .param("id", versionId)
            .update();
    }

    public void insertTable(TableDictionary table) {
        jdbc.sql("""
                insert into table_dictionary
                  (id, tenant_id, version_id, bos_table_id, table_code, table_name,
                   subsystem, category, meta_text, source_status, source_error)
                values
                  (:id, :tenant, :version, :bosTableId, :tableCode, :tableName,
                   :subsystem, :category, :metaText, :sourceStatus, :sourceError)
                """)
            .param("id", table.id())
            .param("tenant", table.tenantId())
            .param("version", table.versionId())
            .param("bosTableId", table.bosTableId())
            .param("tableCode", table.tableCode())
            .param("tableName", table.tableName())
            .param("subsystem", table.subsystem())
            .param("category", table.category())
            .param("metaText", table.metaText())
            .param("sourceStatus", table.sourceStatus())
            .param("sourceError", table.sourceError())
            .update();
    }

    public void insertField(FieldDictionary field) {
        jdbc.sql("""
                insert into field_dictionary
                  (id, tenant_id, version_id, table_dictionary_id, section, field_code,
                   description, data_type, default_value, related_table, remark, is_sensitive, is_cost)
                values
                  (:id, :tenant, :version, :tableId, :section, :fieldCode,
                   :description, :dataType, :defaultValue, :relatedTable, :remark, :sensitive, :cost)
                """)
            .param("id", field.id())
            .param("tenant", field.tenantId())
            .param("version", field.versionId())
            .param("tableId", field.tableDictionaryId())
            .param("section", field.section())
            .param("fieldCode", field.fieldCode())
            .param("description", field.description())
            .param("dataType", field.dataType())
            .param("defaultValue", field.defaultValue())
            .param("relatedTable", field.relatedTable())
            .param("remark", field.remark())
            .param("sensitive", field.sensitive())
            .param("cost", field.cost())
            .update();
    }

    public Optional<TableDictionary> findTable(UUID tenantId, UUID versionId, String tableCode) {
        return jdbc.sql("""
                select id, tenant_id, version_id, bos_table_id, table_code, table_name,
                       subsystem, category, meta_text, source_status, source_error
                from table_dictionary
                where tenant_id = :tenant and version_id = :version and table_code = :code
                """)
            .param("tenant", tenantId)
            .param("version", versionId)
            .param("code", tableCode)
            .query(this::mapTable)
            .optional();
    }

    public List<TableDictionary> findTables(UUID tenantId, UUID versionId, String keyword, int limit) {
        String like = keyword == null || keyword.isBlank()
            ? null
            : "%" + keyword.trim().toLowerCase(java.util.Locale.ROOT) + "%";
        return jdbc.sql("""
                select id, tenant_id, version_id, bos_table_id, table_code, table_name,
                       subsystem, category, meta_text, source_status, source_error
                from table_dictionary
                where tenant_id = :tenant and version_id = :version
                  and (cast(:like as text) is null
                       or lower(table_code) like :like
                       or lower(table_name) like :like)
                order by table_code
                limit :limit
                """)
            .param("tenant", tenantId)
            .param("version", versionId)
            .param("like", like)
            .param("limit", limit)
            .query(this::mapTable)
            .list();
    }

    public List<FieldDictionary> findFields(UUID tenantId, UUID versionId, UUID tableId) {
        return jdbc.sql("""
                select id, tenant_id, version_id, table_dictionary_id, section, field_code,
                       description, data_type, default_value, related_table, remark, is_sensitive, is_cost
                from field_dictionary
                where tenant_id = :tenant and version_id = :version and table_dictionary_id = :table
                order by section, field_code
                """)
            .param("tenant", tenantId)
            .param("version", versionId)
            .param("table", tableId)
            .query(this::mapField)
            .list();
    }

    public void updateErpConnectionVersion(UUID tenantId, String version) {
        jdbc.sql("update erp_connection set table_dict_version = :version where tenant_id = :tenant")
            .param("version", version)
            .param("tenant", tenantId)
            .update();
    }

    private DictionaryVersion mapVersion(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new DictionaryVersion(
            rs.getObject("id", UUID.class),
            rs.getObject("tenant_id", UUID.class),
            rs.getString("version"),
            rs.getString("status"),
            rs.getString("source"),
            rs.getInt("table_count"),
            rs.getInt("field_count"),
            rs.getInt("failed_table_count"),
            rs.getObject("imported_by", UUID.class),
            rs.getObject("imported_at", java.time.OffsetDateTime.class));
    }

    private TableDictionary mapTable(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new TableDictionary(
            rs.getObject("id", UUID.class),
            rs.getObject("tenant_id", UUID.class),
            rs.getObject("version_id", UUID.class),
            rs.getInt("bos_table_id"),
            rs.getString("table_code"),
            rs.getString("table_name"),
            rs.getString("subsystem"),
            rs.getString("category"),
            rs.getString("meta_text"),
            rs.getString("source_status"),
            rs.getString("source_error"));
    }

    private FieldDictionary mapField(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new FieldDictionary(
            rs.getObject("id", UUID.class),
            rs.getObject("tenant_id", UUID.class),
            rs.getObject("version_id", UUID.class),
            rs.getObject("table_dictionary_id", UUID.class),
            rs.getString("section"),
            rs.getString("field_code"),
            rs.getString("description"),
            rs.getString("data_type"),
            rs.getString("default_value"),
            rs.getString("related_table"),
            rs.getString("remark"),
            rs.getBoolean("is_sensitive"),
            rs.getBoolean("is_cost"));
    }
}
