package dev.zurab.bulkimport.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class ExecutorConfig {

    /**
     * Fixed-size worker pool with a bounded queue. When both are full, {@code execute} throws
     * {@code TaskRejectedException}, which the API turns into 503 + Retry-After.
     */
    @Bean
    ThreadPoolTaskExecutor importExecutor(ImportProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.workers());
        executor.setMaxPoolSize(properties.workers());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setThreadNamePrefix("import-");
        return executor;
    }
}
