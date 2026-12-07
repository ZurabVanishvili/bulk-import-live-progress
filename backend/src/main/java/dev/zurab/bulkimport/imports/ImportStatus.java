package dev.zurab.bulkimport.imports;

public enum ImportStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    /** The application stopped while the job was queued or running; it can be resumed from its checkpoint. */
    INTERRUPTED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
