package com.cdagent.dictionary;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class DictionaryService {

    /**
     * 单次表清单返回上限，避免把整本字典一次性交给模型。
     */
    public static final int TABLE_LIMIT = 200;

    private final DictionaryRepository repository;
    private final TenantTransaction tenantTransaction;
    private final AuditWriter auditWriter;

    public DictionaryService(DictionaryRepository repository, TenantTransaction tenantTransaction,
                             AuditWriter auditWriter) {
        this.repository = repository;
        this.tenantTransaction = tenantTransaction;
        this.auditWriter = auditWriter;
    }

    public DictionaryVersion importVersion(UUID tenantId, DictionaryBundle bundle) {
        return importVersion(tenantId, null, bundle);
    }

    public DictionaryVersion importVersion(UUID tenantId, UUID actorId, DictionaryBundle bundle) {
        DictionaryBundle normalized = normalize(bundle);
        int fieldCount = normalized.tables().stream().mapToInt(t -> t.fields().size()).sum();
        int failedCount = (int) normalized.tables().stream()
            .filter(t -> "failed".equals(t.sourceStatus())).count();

        return tenantTransaction.execute(tenantId, () -> {
            repository.deactivateAll(tenantId);
            UUID versionId = UUID.randomUUID();
            DictionaryVersion version = new DictionaryVersion(
                versionId, tenantId, normalized.version(), "active", normalized.source(),
                normalized.tables().size(), fieldCount, failedCount, actorId, OffsetDateTime.now());
            repository.insertVersion(version);

            for (DictionaryBundle.TableEntry table : normalized.tables()) {
                UUID tableId = UUID.randomUUID();
                repository.insertTable(new TableDictionary(
                    tableId, tenantId, versionId, table.bosTableId(), table.tableCode(),
                    table.tableName(), table.subsystem(), table.category(), table.metaText(),
                    table.sourceStatus(), table.sourceError()));
                for (DictionaryBundle.FieldEntry field : table.fields()) {
                    repository.insertField(new FieldDictionary(
                        UUID.randomUUID(), tenantId, versionId, tableId, field.section(),
                        field.fieldCode(), field.description(), field.dataType(), field.defaultValue(),
                        field.relatedTable(), field.remark(), field.sensitive(), field.cost()));
                }
            }

            repository.updateErpConnectionVersion(tenantId, normalized.version());
            auditWriter.append(tenantId, actorId, "dictionary.imported", "dictionary_version",
                versionId.toString(), "success", null, null, UUID.randomUUID().toString(),
                Map.of(
                    "version", normalized.version(),
                    "tableCount", normalized.tables().size(),
                    "fieldCount", fieldCount,
                    "failedTableCount", failedCount,
                    "source", safe(normalized.source())));
            return version;
        });
    }

    public void activate(UUID tenantId, String version) {
        activate(tenantId, null, version);
    }

    public void activate(UUID tenantId, UUID actorId, String version) {
        tenantTransaction.execute(tenantId, () -> {
            String previous = repository.findActive(tenantId).map(DictionaryVersion::version).orElse("none");
            DictionaryVersion target = repository.findVersion(tenantId, version)
                .orElseThrow(() -> new UnknownDictionaryVersionException(version));
            repository.deactivateAll(tenantId);
            repository.activate(tenantId, target.id());
            repository.updateErpConnectionVersion(tenantId, target.version());
            auditWriter.append(tenantId, actorId, "dictionary.activated", "dictionary_version",
                target.id().toString(), "success", null, null, UUID.randomUUID().toString(),
                Map.of("from", previous, "to", target.version()));
            return null;
        });
    }

    public String activeVersion(UUID tenantId) {
        return tenantTransaction.execute(tenantId, () -> repository.findActive(tenantId)
            .map(DictionaryVersion::version)
            .orElseThrow(() -> new UnknownDictionaryVersionException("active")));
    }

    public List<FieldDictionary> fields(UUID tenantId, String tableCode) {
        return tenantTransaction.execute(tenantId, () -> {
            DictionaryVersion version = repository.findActive(tenantId)
                .orElseThrow(() -> new UnknownDictionaryVersionException("active"));
            return loadFields(tenantId, version.id(), tableCode);
        });
    }

    public List<FieldDictionary> fields(UUID tenantId, String version, String tableCode) {
        return tenantTransaction.execute(tenantId, () -> {
            DictionaryVersion resolved = repository.findVersion(tenantId, version)
                .orElseThrow(() -> new UnknownDictionaryVersionException(version));
            return loadFields(tenantId, resolved.id(), tableCode);
        });
    }

    public List<TableDictionary> tables(UUID tenantId, String keyword) {
        return tenantTransaction.execute(tenantId, () -> {
            DictionaryVersion version = repository.findActive(tenantId)
                .orElseThrow(() -> new UnknownDictionaryVersionException("active"));
            return repository.findTables(tenantId, version.id(), keyword, TABLE_LIMIT);
        });
    }

    public FieldDictionary requireField(UUID tenantId, String tableCode, String fieldCode) {
        String normalized = DictionaryBundle.normalizeFieldCode(fieldCode);
        return fields(tenantId, tableCode).stream()
            .filter(field -> field.fieldCode().equals(normalized))
            .findFirst()
            .orElseThrow(() -> new UnknownFieldException(tableCode, normalized));
    }

    private List<FieldDictionary> loadFields(UUID tenantId, UUID versionId, String tableCode) {
        String normalized = normalizeTableCode(tableCode);
        TableDictionary table = repository.findTable(tenantId, versionId, normalized)
            .orElseThrow(() -> new UnknownTableException(normalized));
        return repository.findFields(tenantId, versionId, table.id());
    }

    private static DictionaryBundle normalize(DictionaryBundle bundle) {
        Set<String> tableCodes = new LinkedHashSet<>();
        List<DictionaryBundle.TableEntry> tables = new ArrayList<>();
        for (DictionaryBundle.TableEntry table : bundle.tables()) {
            if (!tableCodes.add(table.tableCode())) {
                throw new IllegalArgumentException("duplicate tableCode: " + table.tableCode());
            }
            Map<String, DictionaryBundle.FieldEntry> fields = new LinkedHashMap<>();
            for (DictionaryBundle.FieldEntry field : table.fields()) {
                fields.put(field.section() + "|" + field.fieldCode(), field);
            }
            tables.add(new DictionaryBundle.TableEntry(
                table.bosTableId(), table.tableCode(), table.tableName(), table.subsystem(),
                table.category(), table.metaText(), table.sourceStatus(), table.sourceError(),
                new ArrayList<>(fields.values())));
        }
        return new DictionaryBundle(bundle.version(), bundle.source(), tables);
    }

    private static String normalizeTableCode(String tableCode) {
        if (tableCode == null || tableCode.isBlank()) {
            throw new UnknownTableException("");
        }
        return tableCode.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
