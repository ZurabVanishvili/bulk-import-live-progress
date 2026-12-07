package dev.zurab.bulkimport.imports;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A validated data row, ready to insert. {@code rowNumber} is 1-based and excludes the header line. */
public record CustomerRow(
        long rowNumber,
        String externalId,
        String email,
        String fullName,
        String countryCode,
        LocalDate signupDate,
        BigDecimal creditLimit) {
}
