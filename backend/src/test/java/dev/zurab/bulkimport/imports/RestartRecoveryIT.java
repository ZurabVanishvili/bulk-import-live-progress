package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.BulkImportApplication;
import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.TestDatabase;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongPredicate;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Stops the application in the middle of an import, starts a fresh instance against the same database and
 * upload directory, and resumes the job.
 */
class RestartRecoveryIT {

    private static final int CHUNK_SIZE = 100;

    @Test
    void interruptedImportResumesFromCheckpointWithoutDuplicates() throws Exception {
        Map<String, Object> properties = new HashMap<>(TestDatabase.properties());
        properties.put("server.port", "0");
        properties.put("app.import.storage-dir", Files.createTempDirectory("bulk-import-restart").toString());
        properties.put("app.import.chunk-size", CHUNK_SIZE);
        properties.put("app.import.jdbc-batch-size", 40);
        properties.put("app.import.demo-throttle-per-chunk", "40ms");
        properties.put("app.security.user-password", "pw");
        properties.put("app.security.admin-password", "admin-pw");

        JdbcTemplate db = new JdbcTemplate(new DriverManagerDataSource(
                TestDatabase.POSTGRES.getJdbcUrl(), TestDatabase.POSTGRES.getUsername(),
                TestDatabase.POSTGRES.getPassword()));

        long rows = 5_000;
        LongPredicate invalid = row -> row % 40 == 0;
        long invalidRows = CsvFixture.countInvalid(rows, invalid);

        UUID id;
        try (ConfigurableApplicationContext first = start(properties)) {
            ApiSession alice = ApiSession.login(port(first), "alice", "pw");
            id = alice.uploadAccepted("restart.csv", CsvFixture.customers(rows, invalid));
            await().atMost(Duration.ofSeconds(30)).until(() -> checkpoint(db, id) >= 500);
        } // context closes while the import is running

        String statusAfterStop = db.queryForObject("select status from import_job where id = ?", String.class, id);
        long checkpoint = checkpoint(db, id);
        long failedSoFar = db.queryForObject("select failed_rows from import_job where id = ?", Long.class, id);
        assertThat(statusAfterStop).as("left as after a crash").isEqualTo("RUNNING");
        assertThat(checkpoint).isLessThan(rows);
        assertThat(checkpoint % CHUNK_SIZE).isZero();
        assertThat(count(db, "customer", id)).isEqualTo(checkpoint - failedSoFar);

        try (ConfigurableApplicationContext second = start(properties)) {
            ApiSession alice = ApiSession.login(port(second), "alice", "pw");
            alice.job(id).then()
                    .body("status", equalTo("INTERRUPTED"))
                    .body("resumable", equalTo(true))
                    .body("processedRows", equalTo((int) checkpoint));

            alice.request().post("/api/imports/" + id + "/resume").then().statusCode(202);
            alice.awaitStatus(id, "COMPLETED").then()
                    .body("processedRows", equalTo((int) rows))
                    .body("failedRows", equalTo((int) invalidRows));
        }

        assertThat(count(db, "customer", id)).isEqualTo(rows - invalidRows);
        assertThat(db.queryForObject(
                "select count(distinct row_number) from customer where job_id = ?", Long.class, id))
                .isEqualTo(rows - invalidRows);
        assertThat(count(db, "import_error", id)).isEqualTo(invalidRows);
        assertThat(db.queryForObject(
                "select count(distinct row_number) from import_error where job_id = ?", Long.class, id))
                .isEqualTo(invalidRows);
    }

    private static ConfigurableApplicationContext start(Map<String, Object> properties) {
        // Command-line arguments, because builder default properties rank below application.yml.
        String[] args = properties.entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toArray(String[]::new);
        return new SpringApplicationBuilder(BulkImportApplication.class).run(args);
    }

    private static int port(ConfigurableApplicationContext context) {
        return context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
    }

    private static long checkpoint(JdbcTemplate db, UUID id) {
        return db.queryForObject("select last_committed_row from import_job where id = ?", Long.class, id);
    }

    private static long count(JdbcTemplate db, String table, UUID id) {
        return db.queryForObject("select count(*) from " + table + " where job_id = ?", Long.class, id);
    }
}
