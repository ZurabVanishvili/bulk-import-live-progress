package dev.zurab.bulkimport.support;

import java.util.function.LongPredicate;

/** Builds customer CSV content for tests. Rows are numbered from 1 (the first line after the header). */
public final class CsvFixture {

    public static final String HEADER = "external_id,email,full_name,country_code,signup_date,credit_limit";

    private CsvFixture() {
    }

    public static String validRow(long row) {
        return "C%07d,user%d@example.test,Customer %d,DE,2021-03-%02d,%d.50"
                .formatted(row, row, row, row % 28 + 1, row % 10_000);
    }

    /** Same row with an invalid email: exactly one validation error. */
    public static String invalidRow(long row) {
        return "C%07d,not-an-email,Customer %d,DE,2021-03-01,10.00".formatted(row, row);
    }

    public static String customers(long rows, LongPredicate invalid) {
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        for (long row = 1; row <= rows; row++) {
            csv.append(invalid.test(row) ? invalidRow(row) : validRow(row)).append('\n');
        }
        return csv.toString();
    }

    public static long countInvalid(long rows, LongPredicate invalid) {
        long count = 0;
        for (long row = 1; row <= rows; row++) {
            if (invalid.test(row)) {
                count++;
            }
        }
        return count;
    }
}
