package dev.zurab.bulkimport.web;

import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Maps domain exceptions to RFC 7807 problem details; framework exceptions are handled by the superclass. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    static final String RETRY_AFTER_SECONDS = "30";

    @ExceptionHandler(ImportNotFoundException.class)
    ProblemDetail notFound(ImportNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Import not found", e.getMessage());
    }

    @ExceptionHandler(ImportAccessDeniedException.class)
    ProblemDetail forbidden(ImportAccessDeniedException e) {
        return problem(HttpStatus.FORBIDDEN, "Access denied", e.getMessage());
    }

    @ExceptionHandler(ImportStateException.class)
    ProblemDetail conflict(ImportStateException e) {
        return problem(HttpStatus.CONFLICT, "Invalid import state", e.getMessage());
    }

    @ExceptionHandler(InvalidUploadException.class)
    ProblemDetail badUpload(InvalidUploadException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid upload", e.getMessage());
    }

    @ExceptionHandler(ImportQueueFullException.class)
    ResponseEntity<ProblemDetail> queueFull(ImportQueueFullException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "Import queue is full", e.getMessage()));
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setType(URI.create("about:blank"));
        return problem;
    }
}
