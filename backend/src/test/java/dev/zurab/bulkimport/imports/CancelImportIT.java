package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import java.time.Duration;
import java.util.UUID;
import java.util.function.LongPredicate;
import org.junit.jupiter.api.Test;

class CancelImportIT extends IntegrationTest {

    @Test
    void cancelStopsARunningImportAfterTheCurrentChunk() {
        ApiSession alice = login("alice");
        long rows = 20_000;
        LongPredicate invalid = row -> row % 100 == 7;
        UUID id = alice.uploadAccepted("cancel-me.csv", CsvFixture.customers(rows, invalid));

        await().atMost(Duration.ofSeconds(30))
                .until(() -> alice.job(id).<Integer>path("processedRows") >= 300);
        alice.request().post("/api/imports/" + id + "/cancel").then()
                .statusCode(202)
                .body("cancelRequested", equalTo(true));

        var job = alice.awaitStatus(id, "CANCELLED");
        long processed = job.<Integer>path("processedRows");
        long failed = job.<Integer>path("failedRows");
        assertThat(processed).isBetween(300L, rows - 1);
        assertThat(processed % CHUNK_SIZE).as("stops on a chunk boundary").isZero();
        assertThat(failed).isEqualTo(CsvFixture.countInvalid(processed, invalid));
        assertThat(customerCount(id)).isEqualTo(processed - failed);
        assertThat(errorCount(id)).isEqualTo(failed);

        alice.request().post("/api/imports/" + id + "/cancel").then()
                .statusCode(409)
                .contentType("application/problem+json");
    }

    @Test
    void resumeIsRejectedForJobsThatWereNotInterrupted() {
        ApiSession bob = login("bob");
        UUID id = bob.uploadAccepted("done.csv", CsvFixture.customers(3, row -> false));
        bob.awaitStatus(id, "COMPLETED");
        bob.request().post("/api/imports/" + id + "/resume").then()
                .statusCode(409)
                .body("title", equalTo("Invalid import state"));
    }
}
