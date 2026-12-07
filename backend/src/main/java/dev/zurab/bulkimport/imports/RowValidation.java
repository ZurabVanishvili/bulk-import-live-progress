package dev.zurab.bulkimport.imports;

import java.util.List;

public sealed interface RowValidation {

    record Valid(CustomerRow row) implements RowValidation {
    }

    record Invalid(List<RowError> errors) implements RowValidation {
    }
}
