package com.cdagent.dictionary;

import java.time.OffsetDateTime;
import java.util.UUID;

public record DictionaryVersion(
    UUID id,
    UUID tenantId,
    String version,
    String status,
    String source,
    int tableCount,
    int fieldCount,
    int failedTableCount,
    UUID importedBy,
    OffsetDateTime importedAt
) {
}
