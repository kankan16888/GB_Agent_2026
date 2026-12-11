package com.cdagent.dictionary;

import java.util.UUID;

public record FieldDictionary(
    UUID id,
    UUID tenantId,
    UUID versionId,
    UUID tableDictionaryId,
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
}
