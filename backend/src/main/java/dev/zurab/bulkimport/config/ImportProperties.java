package dev.zurab.bulkimport.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Tuning knobs of the import pipeline.
 *
 * @param storageDir           where uploads are staged on disk before stream-parsing
 * @param chunkSize            rows per database transaction (and per checkpoint)
 * @param jdbcBatchSize        rows per JDBC batch flush inside a chunk
 * @param workers              concurrent import jobs
 * @param queueCapacity        jobs waiting for a worker before uploads are rejected
 * @param demoThrottlePerChunk sleep after each committed chunk; demo recordings only, 0 by default
 */
@Validated
@ConfigurationProperties("app.import")
public record ImportProperties(
        @NotNull Path storageDir,
        @Min(1) int chunkSize,
        @Min(1) int jdbcBatchSize,
        @Min(1) int workers,
        @Min(0) int queueCapacity,
        @NotNull Duration demoThrottlePerChunk) {
}
