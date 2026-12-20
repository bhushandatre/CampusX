package com.campusx.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Distributed tracing (OpenTelemetry via Micrometer Tracing, exported over OTLP to Jaeger).
 * Spans are created automatically for HTTP requests, KafkaTemplate sends and @KafkaListener consumers
 * (spring.kafka.*.observation-enabled), and the outbox relay continues the request's trace (TraceCarrier).
 */
@Configuration
public class TracingConfig {

    /**
     * Scheduled jobs are observed too, and the outbox relay polls every 200 ms: that would be five useless
     * traces a second. The relay makes its own span when there is something to send.
     */
    @Bean
    ObservationPredicate skipScheduledTaskObservations() {
        return (name, context) -> !"tasks.scheduled.execution".equals(name);
    }
}
