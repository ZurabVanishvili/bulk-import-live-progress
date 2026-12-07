package dev.zurab.bulkimport.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class: full application on a random port against a real PostgreSQL (Testcontainers).
 * Small chunks plus a short per-chunk pause make progress observable in tests.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.import.chunk-size=" + IntegrationTest.CHUNK_SIZE,
        "app.import.jdbc-batch-size=40",
        "app.import.workers=2",
        "app.import.queue-capacity=3",
        "app.import.demo-throttle-per-chunk=20ms",
        "app.security.user-password=" + IntegrationTest.USER_PASSWORD,
        "app.security.admin-password=" + IntegrationTest.ADMIN_PASSWORD
})
public abstract class IntegrationTest {

    public static final int CHUNK_SIZE = 100;
    public static final String USER_PASSWORD = "test-user-pass";
    public static final String ADMIN_PASSWORD = "test-admin-pass";

    private static final Path STORAGE = createStorageDir();

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestDatabase.properties().forEach((key, value) -> registry.add(key, () -> value));
        registry.add("app.import.storage-dir", STORAGE::toString);
    }

    protected ApiSession login(String username) {
        return ApiSession.login(port, username, "admin".equals(username) ? ADMIN_PASSWORD : USER_PASSWORD);
    }

    protected long customerCount(UUID jobId) {
        return jdbc.queryForObject("select count(*) from customer where job_id = ?", Long.class, jobId);
    }

    protected long errorCount(UUID jobId) {
        return jdbc.queryForObject("select count(*) from import_error where job_id = ?", Long.class, jobId);
    }

    private static Path createStorageDir() {
        try {
            return Files.createTempDirectory("bulk-import-it");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
