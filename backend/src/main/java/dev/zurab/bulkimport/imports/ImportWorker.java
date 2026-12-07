package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.config.ImportProperties;
import java.io.Reader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Processes one import job: stream-parses the staged file and writes it in chunked transactions.
 *
 * <p>Each chunk (validated rows, row errors and the checkpoint) commits atomically. A fatal error rolls back
 * only the current chunk and marks the job FAILED. Cancellation and shutdown are honoured between chunks.
 * On shutdown the job is left RUNNING, exactly as after a crash; startup recovery then marks it INTERRUPTED
 * and it can be resumed from the checkpoint.
 */
@Component
public class ImportWorker implements ApplicationListener<ContextClosedEvent> {

    private static final Logger log = LoggerFactory.getLogger(ImportWorker.class);
    private static final Duration SHUTDOWN_WAIT = Duration.ofSeconds(30);

    private final ImportJobRepository jobs;
    private final CustomerRepository customers;
    private final ImportErrorRepository errors;
    private final CustomerRowValidator validator;
    private final UploadStorage storage;
    private final ProgressPublisher publisher;
    private final TransactionTemplate transaction;
    private final ImportProperties properties;

    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicInteger activeJobs = new AtomicInteger();

    public ImportWorker(ImportJobRepository jobs, CustomerRepository customers, ImportErrorRepository errors,
                        CustomerRowValidator validator, UploadStorage storage, ProgressPublisher publisher,
                        TransactionTemplate transaction, ImportProperties properties) {
        this.jobs = jobs;
        this.customers = customers;
        this.errors = errors;
        this.validator = validator;
        this.storage = storage;
        this.publisher = publisher;
        this.transaction = transaction;
        this.properties = properties;
    }

    public void run(UUID jobId) {
        if (stopping.get()) {
            return; // stays QUEUED; startup recovery marks it INTERRUPTED
        }
        activeJobs.incrementAndGet();
        try {
            process(jobId);
        } catch (RuntimeException e) {
            log.error("Unexpected error in import {}", jobId, e);
        } finally {
            activeJobs.decrementAndGet();
        }
    }

    private void process(UUID jobId) {
        if (!jobs.markRunning(jobId)) {
            log.info("Import {} is no longer queued; skipping", jobId);
            return;
        }
        ImportJob job = jobs.findById(jobId).orElseThrow();
        publisher.publish(job, 0);

        long resumedFrom = job.lastCommittedRow();
        long committedRow = resumedFrom;
        long startNanos = System.nanoTime();
        try (Reader reader = storage.openReader(Path.of(job.storedPath()));
             CSVParser parser = CustomerCsv.FORMAT.parse(reader)) {
            CustomerCsv.requireHeader(parser.getHeaderNames());
            Iterator<CSVRecord> records = parser.iterator();
            for (long skipped = 0; skipped < resumedFrom && records.hasNext(); skipped++) {
                records.next(); // rows up to the checkpoint are already committed
            }
            while (records.hasNext()) {
                long firstRow = committedRow + 1;
                committedRow = transaction.execute(status -> writeChunk(jobId, records, firstRow));

                ImportJob current = jobs.findById(jobId).orElseThrow();
                publisher.publish(current, rowsPerSecond(committedRow - resumedFrom, startNanos));
                if (current.cancelRequested()) {
                    finish(jobId, job.storedPath(), ImportStatus.CANCELLED, null, committedRow - resumedFrom, startNanos);
                    return;
                }
                if (stopping.get() || !throttle()) {
                    log.info("Shutdown: import {} stops at checkpoint row {}", jobId, committedRow);
                    return;
                }
            }
            finish(jobId, job.storedPath(), ImportStatus.COMPLETED, null, committedRow - resumedFrom, startNanos);
        } catch (Exception e) {
            String message = "Import failed in the chunk starting at data row " + (committedRow + 1)
                    + "; that chunk was rolled back. Cause: " + rootMessage(e);
            log.warn("Import {} failed: {}", jobId, message);
            finish(jobId, job.storedPath(), ImportStatus.FAILED, truncate(message), committedRow - resumedFrom, startNanos);
        }
    }

    /** Runs inside one transaction: inserts valid rows in JDBC batches, records errors, saves the checkpoint. */
    private long writeChunk(UUID jobId, Iterator<CSVRecord> records, long firstRow) {
        int batchSize = properties.jdbcBatchSize();
        List<CustomerRow> batch = new ArrayList<>(batchSize);
        List<RowError> rowErrors = new ArrayList<>();
        long row = firstRow - 1;
        int failedRows = 0;
        while (row - firstRow + 1 < properties.chunkSize() && records.hasNext()) {
            CSVRecord record = records.next();
            row++;
            switch (validator.validate(row, record)) {
                case RowValidation.Valid valid -> {
                    batch.add(valid.row());
                    if (batch.size() >= batchSize) {
                        customers.insertBatch(jobId, batch);
                        batch.clear();
                    }
                }
                case RowValidation.Invalid invalid -> {
                    failedRows++;
                    rowErrors.addAll(invalid.errors());
                }
            }
        }
        if (!batch.isEmpty()) {
            customers.insertBatch(jobId, batch);
        }
        if (!rowErrors.isEmpty()) {
            errors.insertBatch(jobId, rowErrors);
        }
        jobs.saveCheckpoint(jobId, row, failedRows);
        return row;
    }

    private void finish(UUID jobId, String storedPath, ImportStatus status, String error, long rowsThisRun,
                        long startNanos) {
        if (!jobs.finish(jobId, status, error)) {
            log.warn("Import {} could not be moved to {}", jobId, status);
            return;
        }
        storage.delete(storedPath);
        long rate = rowsPerSecond(rowsThisRun, startNanos);
        log.info("Import {} {}: {} rows this run at {} rows/s", jobId, status, rowsThisRun, rate);
        jobs.findById(jobId).ifPresent(job -> publisher.publish(job, rate));
    }

    /** Demo pacing only (off by default). Returns false if the thread was interrupted. */
    private boolean throttle() {
        Duration pause = properties.demoThrottlePerChunk();
        if (pause.isZero()) {
            return true;
        }
        try {
            Thread.sleep(pause);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Stop between chunks and wait until in-flight chunks have committed, before the connection pool closes.
     */
    @Override
    public void onApplicationEvent(ContextClosedEvent event) {
        stopping.set(true);
        long deadline = System.nanoTime() + SHUTDOWN_WAIT.toNanos();
        while (activeJobs.get() > 0 && System.nanoTime() < deadline) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static long rowsPerSecond(long rows, long startNanos) {
        long elapsed = System.nanoTime() - startNanos;
        return elapsed <= 0 ? 0 : Math.round(rows * 1_000_000_000d / elapsed);
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
    }

    private static String truncate(String message) {
        return message.length() <= 1000 ? message : message.substring(0, 997) + "...";
    }
}
