package dev.zurab.bulkimport.web;

import java.util.UUID;

public class ImportAccessDeniedException extends RuntimeException {

    public ImportAccessDeniedException(UUID id) {
        super("Import " + id + " belongs to another user");
    }
}
