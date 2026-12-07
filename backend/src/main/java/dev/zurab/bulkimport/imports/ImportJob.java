package dev.zurab.bulkimport.imports;

import java.time.Instant;
import java.util.UUID;

/** Persistence model of an import job. Never returned from the API directly; see {@link ImportJobResponse}. */
public record ImportJob(
        UUID id,
        String owner,
        String fileName,
        String storedPath,
        ImportStatus status,
        long totalRows,
        long lastCommittedRow,
        long failedRows,
        boolean cancelRequested,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {
}
