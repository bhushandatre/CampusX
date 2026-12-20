package com.campusx.moderation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Append-only audit trail of admin decisions. Written in the same transaction as the decision itself,
 * so there is never an action without its record (or a record of an action that rolled back).
 * There is no update or delete method on purpose; in production the DB user for the app could also be
 * denied UPDATE/DELETE on this table.
 */
@Component
public class AuditLog {

    public record Entry(Long id, Long adminId, String adminName, String action, String targetType, Long targetId,
                        String details, Instant createdAt) {
    }

    private final JdbcTemplate jdbc;

    public AuditLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void record(Long adminId, String action, String targetType, Long targetId, String details) {
        String cut = details == null ? null : details.length() > 500 ? details.substring(0, 500) : details;
        jdbc.update("INSERT INTO admin_audit_log (admin_id, action, target_type, target_id, details) VALUES (?, ?, ?, ?, ?)",
                adminId, action, targetType, targetId, cut);
    }

    /** Newest first, keyset-paged by id ("before" = smallest id of the previous page). */
    @Transactional(readOnly = true)
    public List<Entry> recent(Long before, int limit) {
        return jdbc.query("""
                SELECT a.id, a.admin_id, u.name, a.action, a.target_type, a.target_id, a.details, a.created_at
                FROM admin_audit_log a JOIN users u ON u.id = a.admin_id
                WHERE a.id < ? ORDER BY a.id DESC LIMIT ?""",
                (rs, i) -> new Entry(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getLong(6), rs.getString(7), rs.getTimestamp(8).toInstant()),
                before == null ? Long.MAX_VALUE : before, Math.min(Math.max(limit, 1), 100));
    }
}
