package com.cdagent.dictionary;

import java.util.UUID;

public record TableDictionary(
    UUID id,
    UUID tenantId,
    UUID versionId,
    int bosTableId,
    String tableCode,
    String tableName,
    String subsystem,
    String category,
    String metaText,
    String sourceStatus,
    String sourceError
) {
}
