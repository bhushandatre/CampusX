package com.campusx.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Carries a trace across the outbox, where it would otherwise break: the event is written by a request
 * thread and published later by the relay's scheduler thread, which knows nothing about that request.
 *
 * We store the W3C "traceparent" (version-traceId-spanId-flags) with the row, and the relay starts a child
 * span of it before sending. KafkaTemplate's observation then puts the header on the Kafka record and the
 * consumer's observation continues the same trace.
 *
 * The header is built from the span's ids directly (not through the configured Propagator), so it works the
 * same whatever propagation format is configured for HTTP.
 */
@Component
public class TraceCarrier {

    private static final Pattern TRACEPARENT = Pattern.compile("00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})");

    private final ObjectProvider<Tracer> tracer;

    public TraceCarrier(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    /** traceparent of the current span, or null outside a trace (or when tracing is off). */
    public String currentTraceParent() {
        Tracer t = tracer.getIfAvailable();
        Span span = t == null ? null : t.currentSpan();
        if (span == null || span.isNoop()) {
            return null;
        }
        TraceContext ctx = span.context();
        boolean sampled = Boolean.TRUE.equals(ctx.sampled());
        return "00-" + ctx.traceId() + "-" + ctx.spanId() + "-" + (sampled ? "01" : "00");
    }

    public <T> T runInTrace(String traceParent, String spanName, Callable<T> work) throws Exception {
        Tracer t = tracer.getIfAvailable();
        Matcher m = traceParent == null ? null : TRACEPARENT.matcher(traceParent);
        if (t == null || m == null || !m.matches()) {
            return work.call();
        }
        TraceContext parent = t.traceContextBuilder().traceId(m.group(1)).spanId(m.group(2))
                .sampled((Integer.parseInt(m.group(3), 16) & 1) == 1).build();
        Span span = t.spanBuilder().setParent(parent).name(spanName).kind(Span.Kind.PRODUCER).start();
        try (Tracer.SpanInScope ignored = t.withSpan(span)) {
            return work.call();
        } catch (Exception ex) {
            span.error(ex);
            throw ex;
        } finally {
            span.end();
        }
    }
}
