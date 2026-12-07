package dev.zurab.bulkimport.imports;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Component;

/** Validates one CSV record. Hand-written (rather than Bean Validation) to keep the hot path allocation-light. */
@Component
public class CustomerRowValidator {

    static final BigDecimal MAX_CREDIT_LIMIT = new BigDecimal("1000000.00");

    private static final Pattern EXTERNAL_ID = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");

    public RowValidation validate(long rowNumber, CSVRecord record) {
        if (record.size() != CustomerCsv.HEADER.size()) {
            return new RowValidation.Invalid(List.of(new RowError(rowNumber, "_row",
                    "expected " + CustomerCsv.HEADER.size() + " columns but found " + record.size())));
        }
        List<RowError> errors = new ArrayList<>(0);

        String externalId = record.get(0);
        if (externalId.isEmpty()) {
            errors.add(new RowError(rowNumber, "external_id", "is required"));
        } else if (externalId.length() > 64) {
            errors.add(new RowError(rowNumber, "external_id", "must be at most 64 characters"));
        } else if (!EXTERNAL_ID.matcher(externalId).matches()) {
            errors.add(new RowError(rowNumber, "external_id", "may contain only letters, digits, '-' and '_'"));
        }

        String email = record.get(1);
        if (email.isEmpty()) {
            errors.add(new RowError(rowNumber, "email", "is required"));
        } else if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            errors.add(new RowError(rowNumber, "email", "is not a valid email address"));
        }

        String fullName = record.get(2);
        if (fullName.isEmpty()) {
            errors.add(new RowError(rowNumber, "full_name", "is required"));
        } else if (fullName.length() > 200) {
            errors.add(new RowError(rowNumber, "full_name", "must be at most 200 characters"));
        }

        String country = record.get(3);
        if (!COUNTRY.matcher(country).matches()) {
            errors.add(new RowError(rowNumber, "country_code", "must be a two-letter uppercase ISO country code"));
        }

        LocalDate signupDate = null;
        try {
            signupDate = LocalDate.parse(record.get(4));
        } catch (DateTimeParseException e) {
            errors.add(new RowError(rowNumber, "signup_date", "must be a date in yyyy-MM-dd format"));
        }

        BigDecimal creditLimit = null;
        try {
            creditLimit = new BigDecimal(record.get(5));
            if (creditLimit.signum() < 0) {
                errors.add(new RowError(rowNumber, "credit_limit", "must not be negative"));
            } else if (creditLimit.scale() > 2) {
                errors.add(new RowError(rowNumber, "credit_limit", "must have at most 2 decimal places"));
            } else if (creditLimit.compareTo(MAX_CREDIT_LIMIT) > 0) {
                errors.add(new RowError(rowNumber, "credit_limit", "must be at most " + MAX_CREDIT_LIMIT));
            }
        } catch (NumberFormatException e) {
            errors.add(new RowError(rowNumber, "credit_limit", "must be a decimal number"));
        }

        if (!errors.isEmpty()) {
            return new RowValidation.Invalid(errors);
        }
        return new RowValidation.Valid(
                new CustomerRow(rowNumber, externalId, email, fullName, country, signupDate, creditLimit));
    }
}
