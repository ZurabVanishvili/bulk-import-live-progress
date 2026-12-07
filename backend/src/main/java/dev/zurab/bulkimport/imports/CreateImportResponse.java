package dev.zurab.bulkimport.imports;

import java.util.UUID;

public record CreateImportResponse(UUID jobId, ImportStatus status, long totalRows) {
}
