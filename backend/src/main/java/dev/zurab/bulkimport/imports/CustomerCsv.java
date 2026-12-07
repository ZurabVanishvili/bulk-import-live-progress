package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.web.InvalidUploadException;
import java.util.List;
import org.apache.commons.csv.CSVFormat;

/** The CSV contract of a customer import. */
public final class CustomerCsv {

    public static final List<String> HEADER =
            List.of("external_id", "email", "full_name", "country_code", "signup_date", "credit_limit");

    /** Data format: header taken from the first line; blank lines are kept so they count as (invalid) rows. */
    public static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setHeader()
            .setSkipHeaderRecord(true)
            .setIgnoreEmptyLines(false)
            .setTrim(true)
            .get();

    /** Format used to read only the header line during upload validation. */
    static final CSVFormat HEADER_ONLY = CSVFormat.DEFAULT.builder().setTrim(true).get();

    private CustomerCsv() {
    }

    public static void requireHeader(List<String> actual) {
        if (!HEADER.equals(actual)) {
            throw new InvalidUploadException("Expected CSV header '" + String.join(",", HEADER)
                    + "' but found '" + String.join(",", actual) + "'");
        }
    }
}
