package dev.zurab.bulkimport.imports;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import dev.zurab.bulkimport.support.StompTestClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.function.LongPredicate;
import org.junit.jupiter.api.Test;

class ImportHappyPathIT extends IntegrationTest {

    @Test
    void importsFileInChunksAndStreamsProgressToTheOwnerOverStomp() throws Exception {
        ApiSession alice = login("alice");
        long rows = 5_000;
        LongPredicate invalid = row -> row % 50 == 0;
        long invalidRows = CsvFixture.countInvalid(rows, invalid);

        List<ProgressMessage> received = new ArrayList<>();
        UUID jobId;
        try (StompTestClient stomp = StompTestClient.connect(alice)) {
            jobId = alice.uploadAccepted("customers.csv", CsvFixture.customers(rows, invalid));
            BlockingQueue<ProgressMessage> messages = stomp.subscribe(jobId);

            ProgressMessage last;
            do {
                last = messages.poll(30, SECONDS);
                assertThat(last).as("next progress message").isNotNull();
                received.add(last);
            } while (last.status() != ImportStatus.COMPLETED);

            assertThat(last.processed()).isEqualTo(rows);
            assertThat(last.total()).isEqualTo(rows);
            assertThat(last.failed()).isEqualTo(invalidRows);
            assertThat(last.rowsPerSec()).isPositive();
            assertThat(stomp.errors()).isEmpty();
        }

        assertThat(received).extracting(ProgressMessage::processed).isSorted();
        assertThat(received)
                .filteredOn(m -> m.status() == ImportStatus.RUNNING && m.processed() > 0 && m.processed() < rows)
                .as("intermediate progress after committed chunks")
                .isNotEmpty()
                .allSatisfy(m -> {
                    assertThat(m.processed() % CHUNK_SIZE).isZero();
                    assertThat(m.total()).isEqualTo(rows);
                    assertThat(m.rowsPerSec()).isPositive();
                });

        alice.job(jobId).then()
                .statusCode(200)
                .body("status", equalTo("COMPLETED"))
                .body("owner", equalTo("alice"))
                .body("fileName", equalTo("customers.csv"))
                .body("processedRows", equalTo((int) rows))
                .body("failedRows", equalTo((int) invalidRows));
        assertThat(customerCount(jobId)).isEqualTo(rows - invalidRows);
        assertThat(errorCount(jobId)).isEqualTo(invalidRows);
    }

    @Test
    void listIsPagedNewestFirstAndScopedToTheCaller() {
        ApiSession bob = login("bob");
        for (int i = 0; i < 3; i++) {
            UUID id = bob.uploadAccepted("small-" + i + ".csv", CsvFixture.customers(10, row -> false));
            bob.awaitStatus(id, "COMPLETED");
        }

        var page = bob.request().queryParam("page", 0).queryParam("size", 2).get("/api/imports");
        page.then()
                .statusCode(200)
                .body("content", hasSize(2))
                .body("content.owner", everyItem(equalTo("bob")))
                .body("page", equalTo(0))
                .body("size", equalTo(2));
        assertThat(page.<Integer>path("totalElements")).isGreaterThanOrEqualTo(3);
        Instant newest = Instant.parse(page.path("content[0].createdAt"));
        Instant older = Instant.parse(page.path("content[1].createdAt"));
        assertThat(newest).isAfterOrEqualTo(older);

        bob.request().queryParam("size", 500).get("/api/imports").then()
                .statusCode(400)
                .contentType("application/problem+json");
    }
}
