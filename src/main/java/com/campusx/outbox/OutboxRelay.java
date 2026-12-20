package com.campusx.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Polls outbox_events and publishes unsent rows to Kafka, oldest first.
 *
 * - SELECT ... FOR UPDATE SKIP LOCKED: several app instances can relay at once without sending the same
 *   row twice; each one skips rows another instance has locked.
 * - Each row is marked sent only after Kafka acknowledged it (acks=all). If the app dies in between,
 *   the row is sent again: at-least-once, which is why consumers are idempotent.
 * - On a send failure the batch stops, so later events for the same key do not overtake earlier ones.
 *
 * Alternative: Debezium reads the MySQL binlog (CDC) and publishes the rows, no polling at all.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final int BATCH = 100;

    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final TraceCarrier traces;

    public OutboxRelay(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                       MeterRegistry meters, TraceCarrier traces) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.tx = tx;
        this.traces = traces;
        Gauge.builder("campusx.outbox.pending", this, OutboxRelay::pending)
                .description("Events written but not yet published to Kafka").register(meters);
    }

    private record Row(long id, String topic, String key, String payload, String traceParent) {
    }

    @Scheduled(fixedDelayString = "${campusx.outbox.poll-interval:200ms}")
    public void relay() {
        int sent;
        do {
            sent = tx.execute(status -> relayBatch());
        } while (sent == BATCH);
    }

    private int relayBatch() {
        List<Row> rows = jdbc.query("""
                SELECT id, topic, msg_key, payload, trace_parent FROM outbox_events
                WHERE sent_at IS NULL ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED""",
                (rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                BATCH);
        int sent = 0;
        for (Row row : rows) {
            try {
                // Continue the trace of the request that wrote the row, so Jaeger shows
                // HTTP request -> outbox relay -> Kafka send -> consumer as one trace.
                traces.runInTrace(row.traceParent(), "outbox relay " + row.topic(),
                        () -> kafka.send(row.topic(), row.key(), row.payload()).get(10, TimeUnit.SECONDS));
            } catch (Exception ex) {
                log.warn("Outbox relay could not publish event {} to {}; will retry", row.id(), row.topic(), ex);
                jdbc.update("UPDATE outbox_events SET attempts = attempts + 1 WHERE id = ?", row.id());
                break;
            }
            jdbc.update("UPDATE outbox_events SET sent_at = ?, attempts = attempts + 1 WHERE id = ?",
                    Timestamp.from(Instant.now()), row.id());
            sent++;
        }
        return sent;
    }

    /** Sent rows are only an audit trail; keep a day of them. */
    @Scheduled(cron = "0 17 * * * *")
    public void cleanUp() {
        int deleted = jdbc.update("DELETE FROM outbox_events WHERE sent_at < ?",
                Timestamp.from(Instant.now().minus(1, ChronoUnit.DAYS)));
        if (deleted > 0) {
            log.info("Deleted {} published outbox events", deleted);
        }
    }

    double pending() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_events WHERE sent_at IS NULL", Long.class);
        return n == null ? 0 : n;
    }
}
