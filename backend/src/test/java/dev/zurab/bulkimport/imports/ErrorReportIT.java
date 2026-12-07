package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import io.restassured.response.Response;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ErrorReportIT extends IntegrationTest {

    @Test
    void invalidRowsAreSkippedAndReportedInTheErrorCsv() {
        String csv = String.join("\n",
                CsvFixture.HEADER,
                CsvFixture.validRow(1),
                "C0000002,not-an-email,Customer 2,DE,2021-03-01,10.00",
                "C0000003,user3@example.test,Customer 3,germany,2021-03-01,-5",
                CsvFixture.validRow(4),
                "C0000005,user5@example.test,Customer 5",
                CsvFixture.validRow(6),
                ",user7@example.test,Customer 7,DE,2021-02-30,10.00",
                "bad id!,user8@example.test,Customer 8,DE,2021-03-01,1.234",
                CsvFixture.validRow(9),
                "C0000010,user10@example.test,\"Customer, with comma\",FR,2020-01-31,999.99") + "\n";

        ApiSession alice = login("alice");
        UUID id = alice.uploadAccepted("mixed.csv", csv);
        alice.awaitStatus(id, "COMPLETED").then()
                .body("totalRows", equalTo(10))
                .body("processedRows", equalTo(10))
                .body("failedRows", equalTo(5));

        Response report = alice.request().get("/api/imports/" + id + "/errors");
        report.then()
                .statusCode(200)
                .contentType("text/csv")
                .header("Content-Disposition", "attachment; filename=\"import-" + id + "-errors.csv\"");
        assertThat(report.asString()).isEqualTo("""
                row,field,reason
                2,email,is not a valid email address
                3,country_code,must be a two-letter uppercase ISO country code
                3,credit_limit,must not be negative
                5,_row,expected 6 columns but found 3
                7,external_id,is required
                7,signup_date,must be a date in yyyy-MM-dd format
                8,external_id,"may contain only letters, digits, '-' and '_'"
                8,credit_limit,must have at most 2 decimal places
                """);

        assertThat(customerCount(id)).isEqualTo(5);
        assertThat(jdbc.queryForObject("select full_name from customer where job_id = ? and row_number = 10",
                String.class, id)).isEqualTo("Customer, with comma");
    }

    @Test
    void errorCsvOfACleanImportHasOnlyTheHeader() {
        ApiSession bob = login("bob");
        UUID id = bob.uploadAccepted("clean.csv", CsvFixture.customers(5, row -> false));
        bob.awaitStatus(id, "COMPLETED");
        assertThat(bob.request().get("/api/imports/" + id + "/errors").asString()).isEqualTo("row,field,reason\n");
    }
}
