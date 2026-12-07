package dev.zurab.bulkimport.imports;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import dev.zurab.bulkimport.support.StompTestClient;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import org.junit.jupiter.api.Test;

class AccessControlIT extends IntegrationTest {

    @Test
    void usersCannotReadCancelResumeOrDownloadOtherUsersImports() {
        ApiSession alice = login("alice");
        ApiSession bob = login("bob");
        UUID id = alice.uploadAccepted("alice.csv", CsvFixture.customers(10, row -> row == 3));
        alice.awaitStatus(id, "COMPLETED");

        bob.job(id).then().statusCode(403).contentType("application/problem+json");
        bob.request().get("/api/imports/" + id + "/errors").then().statusCode(403);
        bob.request().post("/api/imports/" + id + "/cancel").then().statusCode(403);
        bob.request().post("/api/imports/" + id + "/resume").then().statusCode(403);
        bob.request().queryParam("size", 100).get("/api/imports").then()
                .statusCode(200)
                .body("content.id", not(hasItem(id.toString())));

        ApiSession admin = login("admin");
        admin.job(id).then().statusCode(200).body("owner", equalTo("alice"));
        admin.request().queryParam("size", 100).get("/api/imports").then()
                .body("content.id", hasItem(id.toString()));
        assertThat(admin.request().get("/api/imports/" + id + "/errors").asString()).contains("3,email,");

        alice.job(UUID.randomUUID()).then().statusCode(404).body("title", equalTo("Import not found"));
    }

    @Test
    void onlyTheOwnerOrAnAdminCanSubscribeToProgress() throws Exception {
        ApiSession alice = login("alice");
        UUID id = alice.uploadAccepted("watched.csv", CsvFixture.customers(10_000, row -> false));

        try (StompTestClient bob = StompTestClient.connect(login("bob"));
             StompTestClient admin = StompTestClient.connect(login("admin"))) {
            BlockingQueue<ProgressMessage> bobMessages = bob.subscribe(id);
            assertThat(bob.errors().poll(10, SECONDS)).as("STOMP ERROR for bob").contains("ERROR");

            BlockingQueue<ProgressMessage> adminMessages = admin.subscribe(id);
            ProgressMessage message;
            do {
                message = adminMessages.poll(30, SECONDS);
                assertThat(message).as("admin receives progress").isNotNull();
            } while (message.status() != ImportStatus.COMPLETED);
            assertThat(message.processed()).isEqualTo(10_000);
            assertThat(bobMessages).isEmpty();
            assertThat(admin.errors()).isEmpty();
        }
    }

    @Test
    void stompConnectWithoutCsrfTokenIsRejected() throws Exception {
        try (StompTestClient client = StompTestClient.connect(login("alice"), false)) {
            assertThat(client.errors().poll(10, SECONDS)).isNotNull();
        } catch (java.util.concurrent.ExecutionException expected) {
            // the server may also close the connection before the CONNECTED frame
        }
    }
}
