package dev.zurab.bulkimport.imports;

import java.sql.Date;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerRepository {

    private static final String INSERT = """
            insert into customer (job_id, row_number, external_id, email, full_name, country_code,
                                  signup_date, credit_limit)
            values (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbc;

    public CustomerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** One JDBC batch; the driver rewrites it into multi-row INSERTs (reWriteBatchedInserts). */
    public void insertBatch(UUID jobId, List<CustomerRow> rows) {
        jdbc.batchUpdate(INSERT, rows, rows.size(), (ps, row) -> {
            ps.setObject(1, jobId);
            ps.setLong(2, row.rowNumber());
            ps.setString(3, row.externalId());
            ps.setString(4, row.email());
            ps.setString(5, row.fullName());
            ps.setString(6, row.countryCode());
            ps.setDate(7, Date.valueOf(row.signupDate()));
            ps.setBigDecimal(8, row.creditLimit());
        });
    }
}
