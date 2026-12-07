package dev.zurab.bulkimport.imports;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ImportErrorRepository {

    private final JdbcTemplate jdbc;

    public ImportErrorRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertBatch(UUID jobId, List<RowError> errors) {
        jdbc.batchUpdate("insert into import_error (job_id, row_number, field, reason) values (?, ?, ?, ?)",
                errors, errors.size(), (ps, error) -> {
                    ps.setObject(1, jobId);
                    ps.setLong(2, error.rowNumber());
                    ps.setString(3, error.field());
                    ps.setString(4, error.reason());
                });
    }

    /**
     * Streams errors in row order. Runs in a read-only transaction so the PostgreSQL driver uses a
     * server-side cursor (fetch size) instead of loading every error into memory.
     */
    @Transactional(readOnly = true)
    public void forEach(UUID jobId, Consumer<RowError> consumer) {
        jdbc.query(connection -> {
            var ps = connection.prepareStatement(
                    "select row_number, field, reason from import_error where job_id = ? order by row_number, id");
            ps.setObject(1, jobId);
            ps.setFetchSize(1000);
            return ps;
        }, rs -> {
            consumer.accept(new RowError(rs.getLong(1), rs.getString(2), rs.getString(3)));
        });
    }
}
