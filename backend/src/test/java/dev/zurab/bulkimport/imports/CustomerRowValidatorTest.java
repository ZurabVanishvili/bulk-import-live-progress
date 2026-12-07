package dev.zurab.bulkimport.imports;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CustomerRowValidatorTest {

    private final CustomerRowValidator validator = new CustomerRowValidator();

    @Test
    void acceptsAValidRow() {
        RowValidation result = validate("C-001,jane@example.test,Jane Roe,NL,2020-02-29,1000000.00");

        assertThat(result).isEqualTo(new RowValidation.Valid(new CustomerRow(1, "C-001", "jane@example.test",
                "Jane Roe", "NL", LocalDate.of(2020, 2, 29), new BigDecimal("1000000.00"))));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "'',a@example.test,N,DE,2020-01-01,1             | external_id  | is required",
            "a b,a@example.test,N,DE,2020-01-01,1            | external_id  | may contain only letters, digits, '-' and '_'",
            "C1,a@example,N,DE,2020-01-01,1                  | email        | is not a valid email address",
            "C1,'',N,DE,2020-01-01,1                         | email        | is required",
            "C1,a@example.test,'',DE,2020-01-01,1            | full_name    | is required",
            "C1,a@example.test,N,de,2020-01-01,1             | country_code | must be a two-letter uppercase ISO country code",
            "C1,a@example.test,N,DE,01/02/2020,1             | signup_date  | must be a date in yyyy-MM-dd format",
            "C1,a@example.test,N,DE,2021-02-29,1             | signup_date  | must be a date in yyyy-MM-dd format",
            "C1,a@example.test,N,DE,2020-01-01,abc           | credit_limit | must be a decimal number",
            "C1,a@example.test,N,DE,2020-01-01,-0.01         | credit_limit | must not be negative",
            "C1,a@example.test,N,DE,2020-01-01,1.001         | credit_limit | must have at most 2 decimal places",
            "C1,a@example.test,N,DE,2020-01-01,1000000.01    | credit_limit | must be at most 1000000.00",
    })
    void reportsTheFieldAndReason(String line, String field, String reason) {
        RowValidation result = validate(line.replace("''", ""));

        assertThat(result).isInstanceOfSatisfying(RowValidation.Invalid.class, invalid ->
                assertThat(invalid.errors()).containsExactly(new RowError(1, field, reason)));
    }

    @Test
    void reportsEveryInvalidFieldOfARow() {
        RowValidation result = validate(",bad,,xx,never,-1");

        assertThat(result).isInstanceOfSatisfying(RowValidation.Invalid.class, invalid ->
                assertThat(invalid.errors()).extracting(RowError::field)
                        .containsExactly("external_id", "email", "full_name", "country_code", "signup_date",
                                "credit_limit"));
    }

    @Test
    void rejectsWrongColumnCount() {
        RowValidation result = validate("C1,a@example.test");

        assertThat(result).isEqualTo(new RowValidation.Invalid(
                java.util.List.of(new RowError(1, "_row", "expected 6 columns but found 2"))));
    }

    private RowValidation validate(String line) {
        try (CSVParser parser = CustomerCsv.FORMAT.parse(new StringReader(String.join(",", CustomerCsv.HEADER)
                + "\n" + line + "\n"))) {
            CSVRecord record = parser.iterator().next();
            return validator.validate(1, record);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
