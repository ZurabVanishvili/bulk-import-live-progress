package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class QueueFullIT extends IntegrationTest {

    @Test
    void rejectsUploadsWith503WhenAllWorkersAndQueueSlotsAreTaken() {
        ApiSession alice = login("alice");
        // 20,000 rows = 200 chunks with a 20 ms pause each: every job runs for several seconds.
        String slowImport = CsvFixture.customers(20_000, row -> false);

        List<UUID> accepted = new ArrayList<>();
        for (int i = 0; i < 5; i++) { // 2 workers + 3 queue slots
            accepted.add(alice.uploadAccepted("slow-" + i + ".csv", slowImport));
        }

        alice.upload("one-too-many.csv", slowImport).then()
                .statusCode(503)
                .header("Retry-After", "30")
                .contentType("application/problem+json")
                .body("title", equalTo("Import queue is full"));
        assertThat(jdbc.queryForObject("select count(*) from import_job where file_name = 'one-too-many.csv'",
                Long.class)).isZero();

        accepted.forEach(id -> alice.request().post("/api/imports/" + id + "/cancel").then().statusCode(202));
        accepted.forEach(id -> alice.awaitStatus(id, "CANCELLED"));
    }
}
