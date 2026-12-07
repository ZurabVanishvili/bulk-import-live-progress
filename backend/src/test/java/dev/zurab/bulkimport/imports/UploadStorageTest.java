package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;

import dev.zurab.bulkimport.config.ImportProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UploadStorageTest {

    @TempDir
    Path dir;

    /** "~" stands for LF and "^" for CR in the sample contents. */
    @ParameterizedTest
    @CsvSource({
            "h~,         0",
            "h~a~b~,     2",
            "h~a~b,      2",
            "h^~a^~b^~,  2",
            "h,          0",
    })
    void countsDataRowsWhileCopying(String content, long expectedRows) throws IOException {
        String unescaped = content.replace("~", "\n").replace("^", "\r");

        UploadStorage.StoredUpload stored = storage().store(UUID.randomUUID(), stream(unescaped));

        assertThat(stored.dataRows()).isEqualTo(expectedRows);
        assertThat(Files.readString(stored.path())).isEqualTo(unescaped);
    }

    @Test
    void countsRowsAcrossBufferBoundaries() throws IOException {
        String content = "header\n" + "x".repeat(70_000) + "\n" + "row\n".repeat(50_000);

        assertThat(storage().store(UUID.randomUUID(), stream(content)).dataRows()).isEqualTo(50_001);
    }

    @Test
    void readerSkipsByteOrderMark() throws IOException {
        UploadStorage storage = storage();
        Path path = storage.store(UUID.randomUUID(), stream("﻿a,b\n1,2\n")).path();

        assertThat(storage.readHeader(path)).containsExactly("a", "b");
        try (Reader reader = storage.openReader(path)) {
            assertThat((char) reader.read()).isEqualTo('a');
        }
    }

    @Test
    void deleteRemovesTheStagedFile() throws IOException {
        UploadStorage storage = storage();
        Path path = storage.store(UUID.randomUUID(), stream("h\n")).path();

        storage.delete(path.toString());

        assertThat(path).doesNotExist();
    }

    private UploadStorage storage() throws IOException {
        return new UploadStorage(new ImportProperties(dir, 1000, 500, 1, 1, Duration.ZERO));
    }

    private static ByteArrayInputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
