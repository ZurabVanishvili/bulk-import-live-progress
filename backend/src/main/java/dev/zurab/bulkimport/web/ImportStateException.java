package dev.zurab.bulkimport.web;

/** The requested operation is not valid in the job's current status. */
public class ImportStateException extends RuntimeException {

    public ImportStateException(String message) {
        super(message);
    }
}
