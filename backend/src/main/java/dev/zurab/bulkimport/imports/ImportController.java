package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.web.PageResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService imports;

    public ImportController(ImportService imports) {
        this.imports = imports;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CreateImportResponse> upload(@RequestPart("file") MultipartFile file,
                                                       Authentication user) {
        ImportJobResponse job = imports.create(file, user);
        return ResponseEntity.accepted()
                .location(URI.create("/api/imports/" + job.id()))
                .body(new CreateImportResponse(job.id(), job.status(), job.totalRows()));
    }

    @GetMapping
    public PageResponse<ImportJobResponse> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                                Authentication user) {
        return imports.list(page, size, user);
    }

    @GetMapping("/{id}")
    public ImportJobResponse get(@PathVariable UUID id, Authentication user) {
        return imports.get(id, user);
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ImportJobResponse> cancel(@PathVariable UUID id, Authentication user) {
        return ResponseEntity.accepted().body(imports.cancel(id, user));
    }

    @PostMapping("/{id}/resume")
    public ResponseEntity<ImportJobResponse> resume(@PathVariable UUID id, Authentication user) {
        return ResponseEntity.accepted().body(imports.resume(id, user));
    }

    @GetMapping("/{id}/errors")
    public void errors(@PathVariable UUID id, Authentication user, HttpServletResponse response) throws IOException {
        imports.get(id, user); // access check before anything is written
        response.setContentType("text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("import-" + id + "-errors.csv").build().toString());
        imports.writeErrorReport(id, response.getWriter());
    }
}
