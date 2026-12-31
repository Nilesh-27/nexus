package com.nexus.api.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CheckoutAuditService {
    private final JdbcTemplate jdbc;

    public CheckoutAuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void saveFailure(UUID attemptId, String reason) {
        jdbc.update("""
                INSERT INTO checkout_failure_audit (attempt_id, reason)
                VALUES (?, ?)
                """, attemptId, reason);
    }
}
