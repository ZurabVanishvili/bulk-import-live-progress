package dev.zurab.bulkimport.support;

import java.util.Map;
import org.testcontainers.containers.PostgreSQLContainer;

/** One PostgreSQL container shared by every integration test (and every Spring context) in the JVM. */
public final class TestDatabase {

    @SuppressWarnings("resource")
    public static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("bulkimport")
            .withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(512L * 1024 * 1024));

    static {
        POSTGRES.start();
    }

    private TestDatabase() {
    }

    public static Map<String, Object> properties() {
        return Map.of(
                "spring.datasource.url", POSTGRES.getJdbcUrl(),
                "spring.datasource.username", POSTGRES.getUsername(),
                "spring.datasource.password", POSTGRES.getPassword());
    }
}
