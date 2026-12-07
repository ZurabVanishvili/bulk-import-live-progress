package dev.zurab.bulkimport.imports;

/** One validation problem of one data row; a row can have several. */
public record RowError(long rowNumber, String field, String reason) {
}
