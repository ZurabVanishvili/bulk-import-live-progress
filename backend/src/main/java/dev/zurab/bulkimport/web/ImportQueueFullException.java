package dev.zurab.bulkimport.web;

/** The bounded worker queue rejected the job. */
public class ImportQueueFullException extends RuntimeException {

    public ImportQueueFullException() {
        super("All import workers are busy and the queue is full. Retry later.");
    }
}
