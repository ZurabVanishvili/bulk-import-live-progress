package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.config.ImportProperties;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Stages uploads on disk so they are never held in memory and survive a restart (needed for resume).
 * Line counting happens during the copy, so the total is known before parsing starts.
 */
@Component
public class UploadStorage {

    private static final Logger log = LoggerFactory.getLogger(UploadStorage.class);
    private static final int BUFFER_SIZE = 64 * 1024;

    private final Path directory;

    public UploadStorage(ImportProperties properties) throws IOException {
        this.directory = Files.createDirectories(properties.storageDir());
    }

    public record StoredUpload(Path path, long dataRows) {
    }

    public StoredUpload store(UUID jobId, InputStream in) throws IOException {
        Path target = directory.resolve(jobId + ".csv");
        long newlines = 0;
        int lastByte = -1;
        try (OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                for (int i = 0; i < read; i++) {
                    if (buffer[i] == '\n') {
                        newlines++;
                    }
                }
                lastByte = buffer[read - 1];
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(target);
            throw e;
        }
        long lines = newlines + (lastByte != -1 && lastByte != '\n' ? 1 : 0);
        return new StoredUpload(target, Math.max(0, lines - 1));
    }

    /** Opens the staged file as UTF-8, skipping a byte-order mark if present. */
    public Reader openReader(Path path) throws IOException {
        BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
        reader.mark(1);
        if (reader.read() != '﻿') {
            reader.reset();
        }
        return reader;
    }

    public List<String> readHeader(Path path) throws IOException {
        try (Reader reader = openReader(path); CSVParser parser = CustomerCsv.HEADER_ONLY.parse(reader)) {
            var iterator = parser.iterator();
            if (!iterator.hasNext()) {
                return List.of();
            }
            CSVRecord header = iterator.next();
            List<String> values = new ArrayList<>(header.size());
            header.forEach(values::add);
            return values;
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
    }

    public void delete(String path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(Path.of(path));
        } catch (IOException e) {
            log.warn("Could not delete staged upload {}", path, e);
        }
    }
}
