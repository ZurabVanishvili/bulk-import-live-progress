package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class FatalErrorIT extends IntegrationTest {

    @Test
    void fatalErrorRollsBackOnlyTheCurrentChunkAndFailsTheJob() {
        // Chunk size 100, JDBC batch 40: rows 101..140 are already flushed to the database inside the second
        // chunk's transaction when the parser hits the unterminated quote on row 170.
        StringBuilder csv = new StringBuilder(CsvFixture.HEADER).append('\n');
        for (long row = 1; row <= 300; row++) {
            csv.append(row == 170
                    ? "C0000170,\"broken@example.test,Customer 170,DE,2021-03-01,1.00"
                    : CsvFixture.validRow(row)).append('\n');
        }

        ApiSession alice = login("alice");
        UUID id = alice.uploadAccepted("broken.csv", csv.toString());
        alice.awaitStatus(id, "FAILED").then()
                .body("processedRows", equalTo(100))
                .body("failedRows", equalTo(0))
                .body("errorMessage", containsString("chunk starting at data row 101"))
                .body("errorMessage", containsString("EOF reached before encapsulated token finished"));

        assertThat(customerCount(id)).as("only the first, committed chunk is kept").isEqualTo(100);
        assertThat(jdbc.queryForObject("select max(row_number) from customer where job_id = ?", Long.class, id))
                .isEqualTo(100);
        assertThat(errorCount(id)).isZero();
        alice.request().post("/api/imports/" + id + "/resume").then().statusCode(409);
    }
}
