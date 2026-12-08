package com.catalog.bulk;

import java.time.Instant;

public record BulkJobResponse(long id, String status, long attributeId, String selectionMode, int totalCount,
                              int processedCount, int updatedCount, int skippedCount, int failedCount,
                              int conflictCount, String errorMessage, Instant createdAt, Instant startedAt,
                              Instant finishedAt) {
}
