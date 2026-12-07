package dev.zurab.bulkimport.imports;

import java.time.Instant;
import java.util.UUID;

public record ImportJobResponse(
        UUID id,
        String owner,
        String fileName,
        ImportStatus status,
        long totalRows,
        long processedRows,
        long failedRows,
        boolean cancelRequested,
        boolean resumable,
        String errorMessage,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {

    static ImportJobResponse from(ImportJob job) {
        return new ImportJobResponse(job.id(), job.owner(), job.fileName(), job.status(), job.totalRows(),
                job.lastCommittedRow(), job.failedRows(), job.cancelRequested(),
                job.status() == ImportStatus.INTERRUPTED, job.errorMessage(), job.createdAt(), job.startedAt(),
                job.finishedAt());
    }
}
