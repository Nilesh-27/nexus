package com.nexus.api.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class DeadLetterService {
    private final JdbcTemplate jdbc;

    public DeadLetterService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Failure(UUID orderId, Instant failedAt, int attempts, String failureType,
                          boolean duplicateRisk) {}

    public List<Failure> list(int page) {
        return jdbc.query("""
                SELECT order_id, failed_at, failures, failure_type,
                       created_at <= CURRENT_TIMESTAMP - INTERVAL '24 hours' AS duplicate_risk
                FROM order_confirmation_outbox
                WHERE failed_at IS NOT NULL AND sent_at IS NULL
                ORDER BY failed_at, order_id LIMIT 50 OFFSET ?
                """, (row, index) -> new Failure(row.getObject("order_id", UUID.class),
                row.getTimestamp("failed_at").toInstant(), row.getInt("failures"),
                row.getString("failure_type"), row.getBoolean("duplicate_risk")), page * 50L);
    }

    @Transactional
    public boolean retry(UUID orderId, Instant failedAt, boolean acceptDuplicateRisk, String actor) {
        // Lock exactly the failure the operator inspected. A replay cannot retry a later failure.
        int recorded = jdbc.update("""
                INSERT INTO confirmation_recovery_audit
                    (order_id, failed_at, failure_type, failures, requested_by, duplicate_risk_accepted)
                SELECT order_id, failed_at, failure_type, failures, ?, ?
                FROM order_confirmation_outbox
                WHERE order_id = ? AND failed_at = ? AND sent_at IS NULL AND claim_token IS NULL
                  AND (created_at > CURRENT_TIMESTAMP - INTERVAL '24 hours' OR ?)
                FOR UPDATE
                """, actor, acceptDuplicateRisk, orderId, failedAt.atOffset(ZoneOffset.UTC), acceptDuplicateRisk);
        if (recorded == 0) return false;

        jdbc.update("""
                UPDATE order_confirmation_outbox
                SET failed_at = NULL, failure_type = NULL, failures = 0, available_at = CURRENT_TIMESTAMP
                WHERE order_id = ?
                """, orderId);
        return true;
    }
}
