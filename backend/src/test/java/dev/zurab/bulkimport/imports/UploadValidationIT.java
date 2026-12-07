package dev.zurab.bulkimport.imports;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;

import dev.zurab.bulkimport.support.ApiSession;
import dev.zurab.bulkimport.support.CsvFixture;
import dev.zurab.bulkimport.support.IntegrationTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

class UploadValidationIT extends IntegrationTest {

    @Test
    void rejectsFileWithUnexpectedHeader() {
        login("alice").upload("wrong.csv", "id,mail\n1,a@example.test\n").then()
                .statusCode(400)
                .contentType("application/problem+json")
                .body("title", equalTo("Invalid upload"))
                .body("detail", containsString("Expected CSV header"));
    }

    @Test
    void rejectsFileWithoutDataRows() {
        login("alice").upload("header-only.csv", CsvFixture.HEADER + "\n").then()
                .statusCode(400)
                .body("detail", containsString("no data rows"));
    }

    @Test
    void rejectsEmptyFile() {
        login("alice").upload("empty.csv", "").then()
                .statusCode(400)
                .body("detail", equalTo("The uploaded file is empty"));
    }

    @Test
    void acceptsUtf8ByteOrderMark() {
        ApiSession alice = login("alice");
        var id = alice.uploadAccepted("bom.csv", "﻿" + CsvFixture.customers(3, row -> false));
        alice.awaitStatus(id, "COMPLETED").then().body("processedRows", equalTo(3)).body("failedRows", equalTo(0));
    }

    @Test
    void requiresAuthentication() {
        ApiSession.anonymous(port).request().get("/api/imports").then()
                .statusCode(401)
                .contentType("application/problem+json");
    }

    @Test
    void rejectsWrongPassword() {
        ApiSession.anonymous(port).request()
                .contentType(ContentType.URLENC)
                .formParam("username", "alice")
                .formParam("password", "wrong")
                .post("/api/auth/login")
                .then()
                .statusCode(401);
    }

    @Test
    void rejectsStateChangingRequestWithoutCsrfToken() {
        ApiSession alice = login("alice");
        alice.requestWithoutCsrfHeader()
                .multiPart("file", "x.csv", CsvFixture.customers(1, row -> false).getBytes(), "text/csv")
                .post("/api/imports")
                .then()
                .statusCode(403);
    }

    @Test
    void returnsTheCurrentUser() {
        login("admin").request().get("/api/auth/me").then()
                .statusCode(200)
                .body("username", equalTo("admin"))
                .body("roles[0]", equalTo("ADMIN"));
    }
}
