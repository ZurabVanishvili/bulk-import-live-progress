package dev.zurab.bulkimport.imports;

/** STOMP payload sent to {@code /user/queue/imports/{jobId}} after every committed chunk and on status changes. */
public record ProgressMessage(long processed, long total, long failed, long rowsPerSec, ImportStatus status) {

    static ProgressMessage of(ImportJob job, long rowsPerSec) {
        return new ProgressMessage(job.lastCommittedRow(), job.totalRows(), job.failedRows(), rowsPerSec, job.status());
    }
}
