package dev.zurab.bulkimport.imports;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Data access for {@code import_job}. State transitions are conditional UPDATEs
 * ({@code WHERE status = ...}) so concurrent API calls and the worker cannot overwrite each other.
 */
@Repository
public class ImportJobRepository {

    private final JdbcClient jdbc;

    public ImportJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(ImportJob job) {
        jdbc.sql("""
                insert into import_job (id, owner, file_name, stored_path, status, total_rows,
                                        created_at, updated_at)
                values (:id, :owner, :fileName, :storedPath, :status, :totalRows, :createdAt, :createdAt)
                """)
                .param("id", job.id())
                .param("owner", job.owner())
                .param("fileName", job.fileName())
                .param("storedPath", job.storedPath())
                .param("status", job.status().name())
                .param("totalRows", job.totalRows())
                .param("createdAt", Timestamp.from(job.createdAt()))
                .update();
    }

    public Optional<ImportJob> findById(UUID id) {
        return jdbc.sql("select * from import_job where id = :id")
                .param("id", id)
                .query(ImportJobRepository::map)
                .optional();
    }

    public List<ImportJob> findPage(String ownerOrNull, int limit, long offset) {
        return jdbc.sql("""
                select * from import_job
                where (cast(:owner as varchar) is null or owner = :owner)
                order by created_at desc, id
                limit :limit offset :offset
                """)
                .param("owner", ownerOrNull)
                .param("limit", limit)
                .param("offset", offset)
                .query(ImportJobRepository::map)
                .list();
    }

    public long count(String ownerOrNull) {
        return jdbc.sql("select count(*) from import_job where (cast(:owner as varchar) is null or owner = :owner)")
                .param("owner", ownerOrNull)
                .query(Long.class)
                .single();
    }

    public void delete(UUID id) {
        jdbc.sql("delete from import_job where id = :id").param("id", id).update();
    }

    /** QUEUED -> RUNNING. Returns false if the job was cancelled (or otherwise moved) while waiting. */
    public boolean markRunning(UUID id) {
        return jdbc.sql("""
                update import_job
                set status = 'RUNNING', started_at = coalesce(started_at, now()), updated_at = now()
                where id = :id and status = 'QUEUED'
                """)
                .param("id", id)
                .update() == 1;
    }

    /** Persists the checkpoint; must run inside the chunk transaction. */
    public void saveCheckpoint(UUID id, long lastCommittedRow, long failedRowsInChunk) {
        jdbc.sql("""
                update import_job
                set last_committed_row = :row, failed_rows = failed_rows + :failed, updated_at = now()
                where id = :id
                """)
                .param("id", id)
                .param("row", lastCommittedRow)
                .param("failed", failedRowsInChunk)
                .update();
    }

    public boolean isCancelRequested(UUID id) {
        return jdbc.sql("select cancel_requested from import_job where id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    /** RUNNING -> COMPLETED / CANCELLED / FAILED. */
    public boolean finish(UUID id, ImportStatus status, String errorMessage) {
        return jdbc.sql("""
                update import_job
                set status = :status, error_message = :error, stored_path = null,
                    finished_at = now(), updated_at = now(),
                    total_rows = case when :status = 'COMPLETED' then last_committed_row else total_rows end
                where id = :id and status = 'RUNNING'
                """)
                .param("id", id)
                .param("status", status.name())
                .param("error", errorMessage)
                .update() == 1;
    }

    /** A job that has not started yet (QUEUED or INTERRUPTED) is cancelled immediately. */
    public boolean cancelIfNotRunning(UUID id) {
        return jdbc.sql("""
                update import_job
                set status = 'CANCELLED', stored_path = null, finished_at = now(), updated_at = now()
                where id = :id and status in ('QUEUED', 'INTERRUPTED')
                """)
                .param("id", id)
                .update() == 1;
    }

    /** A running job is asked to stop after its current chunk. */
    public boolean requestCancel(UUID id) {
        return jdbc.sql("""
                update import_job set cancel_requested = true, updated_at = now()
                where id = :id and status = 'RUNNING'
                """)
                .param("id", id)
                .update() == 1;
    }

    /** INTERRUPTED -> QUEUED for a resume. */
    public boolean requeueInterrupted(UUID id) {
        return jdbc.sql("""
                update import_job set status = 'QUEUED', cancel_requested = false, updated_at = now()
                where id = :id and status = 'INTERRUPTED'
                """)
                .param("id", id)
                .update() == 1;
    }

    /** Reverts a failed resume submission. */
    public void markInterrupted(UUID id) {
        jdbc.sql("update import_job set status = 'INTERRUPTED', updated_at = now() where id = :id and status = 'QUEUED'")
                .param("id", id)
                .update();
    }

    /**
     * Called once at startup, before the web server accepts requests: any job left QUEUED or RUNNING
     * by the previous process can no longer be making progress.
     */
    public int interruptOrphanedJobs() {
        return jdbc.sql("""
                update import_job
                set status = case when cancel_requested then 'CANCELLED' else 'INTERRUPTED' end,
                    finished_at = case when cancel_requested then now() else finished_at end,
                    updated_at = now()
                where status in ('QUEUED', 'RUNNING')
                """)
                .update();
    }

    private static ImportJob map(ResultSet rs, int rowNum) throws SQLException {
        return new ImportJob(
                rs.getObject("id", UUID.class),
                rs.getString("owner"),
                rs.getString("file_name"),
                rs.getString("stored_path"),
                ImportStatus.valueOf(rs.getString("status")),
                rs.getLong("total_rows"),
                rs.getLong("last_committed_row"),
                rs.getLong("failed_rows"),
                rs.getBoolean("cancel_requested"),
                rs.getString("error_message"),
                instant(rs, "created_at"),
                instant(rs, "started_at"),
                instant(rs, "finished_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
