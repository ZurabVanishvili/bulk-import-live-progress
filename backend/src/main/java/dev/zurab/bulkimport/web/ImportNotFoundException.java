package dev.zurab.bulkimport.web;

import java.util.UUID;

public class ImportNotFoundException extends RuntimeException {

    public ImportNotFoundException(UUID id) {
        super("Import " + id + " does not exist");
    }
}
