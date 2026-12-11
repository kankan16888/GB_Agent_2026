package com.cdagent.dictionary;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 一次导入的字典内容：版本、来源与全部表/字段。
 * 不包含 ERP 地址、账号或密钥。
 */
public record DictionaryBundle(String version, String source, List<TableEntry> tables) {

    public DictionaryBundle {
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("version is required");
        }
        Objects.requireNonNull(tables, "tables");
        tables = List.copyOf(tables);
    }

    public record TableEntry(
        int bosTableId,
        String tableCode,
        String tableName,
        String subsystem,
        String category,
        String metaText,
        String sourceStatus,
        String sourceError,
        List<FieldEntry> fields
    ) {
        public TableEntry {
            if (tableCode == null || tableCode.isBlank()) {
                throw new IllegalArgumentException("tableCode is required");
            }
            tableCode = tableCode.trim().toUpperCase(Locale.ROOT);
            sourceStatus = sourceStatus == null || sourceStatus.isBlank() ? "ok" : sourceStatus;
            fields = fields == null ? List.of() : List.copyOf(fields);
        }
    }

    public record FieldEntry(
        String section,
        String fieldCode,
        String description,
        String dataType,
        String defaultValue,
        String relatedTable,
        String remark,
        boolean sensitive,
        boolean cost
    ) {
        public FieldEntry {
            if (fieldCode == null || fieldCode.isBlank()) {
                throw new IllegalArgumentException("fieldCode is required");
            }
            fieldCode = normalizeFieldCode(fieldCode);
            section = section == null || section.isBlank() ? "检索用字段" : section;
        }
    }

    static String normalizeFieldCode(String fieldCode) {
        return fieldCode.replaceFirst("\\s*\\(AK\\)\\s*$", "").trim().toUpperCase(Locale.ROOT);
    }
}
