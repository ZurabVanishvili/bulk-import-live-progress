package dev.zurab.bulkimport.imports;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * Marks jobs orphaned by the previous process as INTERRUPTED. Runs after all singletons (and therefore
 * Flyway) are initialised but before the web server starts, so it cannot race with new uploads.
 * Assumes a single application instance per database.
 */
@Component
public class ImportRecovery implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(ImportRecovery.class);

    private final ImportJobRepository jobs;

    public ImportRecovery(ImportJobRepository jobs) {
        this.jobs = jobs;
    }

    @Override
    public void afterSingletonsInstantiated() {
        int interrupted = jobs.interruptOrphanedJobs();
        if (interrupted > 0) {
            log.warn("Marked {} unfinished import(s) as INTERRUPTED; they can be resumed", interrupted);
        }
    }
}
