package dev.zurab.bulkimport.support;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;

import io.restassured.http.ContentType;
import io.restassured.http.Cookie;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** A logged-in browser-like HTTP session: session cookie plus the SPA CSRF cookie/header pair. */
public final class ApiSession {

    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    private final int port;
    private final Map<String, String> cookies = new LinkedHashMap<>();

    private ApiSession(int port) {
        this.port = port;
    }

    public static ApiSession anonymous(int port) {
        ApiSession session = new ApiSession(port);
        session.absorb(given().port(port).get("/api/auth/csrf"));
        return session;
    }

    public static ApiSession login(int port, String username, String password) {
        ApiSession session = anonymous(port);
        Response response = session.request()
                .contentType(ContentType.URLENC)
                .formParam("username", username)
                .formParam("password", password)
                .post("/api/auth/login");
        response.then().statusCode(200);
        session.absorb(response);
        return session;
    }

    public RequestSpecification request() {
        RequestSpecification spec = given().port(port).cookies(cookies);
        String csrf = cookies.get("XSRF-TOKEN");
        return csrf == null ? spec : spec.header(CSRF_HEADER, csrf);
    }

    /** Sends the session cookies but omits the CSRF header, like a cross-site form post would. */
    public RequestSpecification requestWithoutCsrfHeader() {
        return given().port(port).cookies(cookies);
    }

    public Response upload(String fileName, String csv) {
        return request()
                .multiPart("file", fileName, csv.getBytes(StandardCharsets.UTF_8), "text/csv")
                .post("/api/imports");
    }

    public UUID uploadAccepted(String fileName, String csv) {
        Response response = upload(fileName, csv);
        response.then().statusCode(202);
        return UUID.fromString(response.path("jobId"));
    }

    public Response job(UUID id) {
        return request().get("/api/imports/" + id);
    }

    public String status(UUID id) {
        return job(id).then().statusCode(200).extract().path("status");
    }

    public Response awaitStatus(UUID id, String... statuses) {
        Set<String> expected = Arrays.stream(statuses).collect(Collectors.toSet());
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(100))
                .until(() -> expected.contains(status(id)));
        return job(id);
    }

    /** Masked CSRF token for the STOMP CONNECT frame. */
    public String stompCsrfToken() {
        Response response = request().get("/api/auth/csrf");
        absorb(response);
        return response.then().statusCode(200).extract().path("token");
    }

    public String cookieHeader() {
        return cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("; "));
    }

    public int port() {
        return port;
    }

    private void absorb(Response response) {
        for (Cookie cookie : response.getDetailedCookies()) {
            if (cookie.getValue() == null || cookie.getValue().isEmpty() || cookie.getMaxAge() == 0) {
                cookies.remove(cookie.getName());
            } else {
                cookies.put(cookie.getName(), cookie.getValue());
            }
        }
    }
}
