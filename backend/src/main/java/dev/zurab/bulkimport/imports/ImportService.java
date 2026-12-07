package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.auth.Roles;
import dev.zurab.bulkimport.web.ImportAccessDeniedException;
import dev.zurab.bulkimport.web.ImportNotFoundException;
import dev.zurab.bulkimport.web.ImportQueueFullException;
import dev.zurab.bulkimport.web.ImportStateException;
import dev.zurab.bulkimport.web.InvalidUploadException;
import dev.zurab.bulkimport.web.PageResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ImportService {

    private static final CSVFormat ERROR_REPORT = CSVFormat.DEFAULT.builder()
            .setHeader("row", "field", "reason")
            .setRecordSeparator('\n')
            .get();

    private final ImportJobRepository jobs;
    private final ImportErrorRepository errors;
    private final UploadStorage storage;
    private final ImportWorker worker;
    private final TaskExecutor importExecutor;
    private final ProgressPublisher publisher;

    public ImportService(ImportJobRepository jobs, ImportErrorRepository errors, UploadStorage storage,
                         ImportWorker worker, TaskExecutor importExecutor, ProgressPublisher publisher) {
        this.jobs = jobs;
        this.errors = errors;
        this.storage = storage;
        this.worker = worker;
        this.importExecutor = importExecutor;
        this.publisher = publisher;
    }

    /** Stages the upload on disk, validates the header, records a QUEUED job and hands it to a worker. */
    public ImportJobResponse create(MultipartFile file, Authentication user) {
        if (file.isEmpty()) {
            throw new InvalidUploadException("The uploaded file is empty");
        }
        UUID id = UUID.randomUUID();
        UploadStorage.StoredUpload stored;
        try (InputStream in = file.getInputStream()) {
            stored = storage.store(id, in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not stage upload", e);
        }
        String storedPath = stored.path().toString();
        try {
            CustomerCsv.requireHeader(storage.readHeader(stored.path()));
            if (stored.dataRows() == 0) {
                throw new InvalidUploadException("The file contains a header but no data rows");
            }
        } catch (IOException | InvalidUploadException e) {
            storage.delete(storedPath);
            throw e instanceof InvalidUploadException invalid ? invalid
                    : new InvalidUploadException("The CSV header could not be read: " + e.getMessage());
        }

        ImportJob job = new ImportJob(id, user.getName(), fileName(file), storedPath, ImportStatus.QUEUED,
                stored.dataRows(), 0, 0, false, null, Instant.now().truncatedTo(ChronoUnit.MICROS), null, null);
        jobs.insert(job);
        try {
            submit(id);
        } catch (ImportQueueFullException e) {
            jobs.delete(id);
            storage.delete(storedPath);
            throw e;
        }
        return ImportJobResponse.from(job);
    }

    public PageResponse<ImportJobResponse> list(int page, int size, Authentication user) {
        String owner = Roles.isAdmin(user) ? null : user.getName();
        var content = jobs.findPage(owner, size, (long) page * size).stream().map(ImportJobResponse::from).toList();
        return PageResponse.of(content, page, size, jobs.count(owner));
    }

    public ImportJobResponse get(UUID id, Authentication user) {
        return ImportJobResponse.from(requireAccessible(id, user));
    }

    /** QUEUED/INTERRUPTED jobs are cancelled at once; a RUNNING job stops after its current chunk. */
    public ImportJobResponse cancel(UUID id, Authentication user) {
        ImportJob job = requireAccessible(id, user);
        if (jobs.cancelIfNotRunning(id)) {
            storage.delete(job.storedPath());
            ImportJob cancelled = load(id);
            publisher.publish(cancelled, 0);
            return ImportJobResponse.from(cancelled);
        }
        if (jobs.requestCancel(id)) {
            return ImportJobResponse.from(load(id));
        }
        throw new ImportStateException("Import " + id + " is already " + load(id).status());
    }

    /** Re-queues an INTERRUPTED job; the worker continues after the persisted checkpoint. */
    public ImportJobResponse resume(UUID id, Authentication user) {
        requireAccessible(id, user);
        if (!jobs.requeueInterrupted(id)) {
            throw new ImportStateException("Only INTERRUPTED imports can be resumed; import " + id + " is "
                    + load(id).status());
        }
        try {
            submit(id);
        } catch (ImportQueueFullException e) {
            jobs.markInterrupted(id);
            throw e;
        }
        return ImportJobResponse.from(load(id));
    }

    /** Writes the error report as CSV (row, field, reason), streaming from the database. */
    public void writeErrorReport(UUID id, Writer writer) throws IOException {
        try (CSVPrinter printer = new CSVPrinter(writer, ERROR_REPORT)) {
            errors.forEach(id, error -> {
                try {
                    printer.printRecord(error.rowNumber(), error.field(), error.reason());
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
    }

    private void submit(UUID id) {
        try {
            importExecutor.execute(() -> worker.run(id));
        } catch (TaskRejectedException e) {
            throw new ImportQueueFullException();
        }
    }

    private ImportJob requireAccessible(UUID id, Authentication user) {
        ImportJob job = load(id);
        if (!Roles.isAdmin(user) && !job.owner().equals(user.getName())) {
            throw new ImportAccessDeniedException(id);
        }
        return job;
    }

    private ImportJob load(UUID id) {
        return jobs.findById(id).orElseThrow(() -> new ImportNotFoundException(id));
    }

    private static String fileName(MultipartFile file) {
        String original = file.getOriginalFilename();
        String name = StringUtils.hasText(original) ? Path.of(original.replace('\\', '/')).getFileName().toString()
                : "upload.csv";
        return name.length() <= 255 ? name : name.substring(name.length() - 255);
    }
}
