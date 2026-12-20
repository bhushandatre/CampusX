package com.campusx.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Inserts an event row with plain JDBC. Called inside the caller's transaction (BEFORE_COMMIT listener),
 * so the row commits or rolls back together with the business change: "save listing" and "announce listing"
 * can no longer disagree.
 */
@Component
public class OutboxWriter {

    private final JdbcTemplate jdbc;
    private final JsonMapper jsonMapper;
    private final TraceCarrier traces;

    public OutboxWriter(JdbcTemplate jdbc, JsonMapper jsonMapper, TraceCarrier traces) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
        this.traces = traces;
    }

    public void write(String topic, String key, Object event) {
        jdbc.update("INSERT INTO outbox_events (topic, msg_key, payload, trace_parent) VALUES (?, ?, ?, ?)",
                topic, key, jsonMapper.writeValueAsString(event), traces.currentTraceParent());
    }
}
