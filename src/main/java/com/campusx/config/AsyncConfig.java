package com.campusx.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * A bounded pool for @Async work and CompletableFuture fan-out.
 *
 * Bounded = fixed max threads AND a fixed queue. An unbounded queue hides overload until memory runs out;
 * with CallerRunsPolicy a full pool makes the caller do the work itself, which naturally slows producers.
 *
 * When to use what:
 *  - @Async: fire-and-forget or simple background work, the caller does not wait.
 *  - CompletableFuture.supplyAsync(..., executor) + allOf: run several independent calls in parallel and
 *    wait for all of them (see ListingService.withImageUrls).
 *  - Virtual threads (spring.threads.virtual.enabled=true, on for requests): best for many blocking I/O
 *    tasks; they are cheap, so no pool sizing. A bounded platform pool still makes sense when you want
 *    to cap concurrency against a shared resource.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    public static final String APP_EXECUTOR = "appExecutor";

    @Bean(name = APP_EXECUTOR)
    public ThreadPoolTaskExecutor appExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("campusx-async-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
