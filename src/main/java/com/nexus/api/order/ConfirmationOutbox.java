package com.nexus.api.order;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ConfirmationOutbox {
    private final JdbcTemplate jdbc;

    public ConfirmationOutbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Never queue a confirmation independently of its order.
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(OrderPlacedEvent event) {
        jdbc.update("INSERT INTO order_confirmation_outbox (order_id, recipient) VALUES (?, ?)",
                event.orderId(), event.customerEmail());
    }

    public List<UUID> dueOrders() {
        return jdbc.queryForList("""
                SELECT order_id FROM order_confirmation_outbox
                WHERE sent_at IS NULL AND failed_at IS NULL AND available_at <= CURRENT_TIMESTAMP
                ORDER BY available_at, order_id LIMIT 20
                """, UUID.class);
    }

    // An atomic conditional UPDATE lets only one worker win, even with identical candidate lists.
    public Optional<OrderPlacedEvent> claim(UUID id, UUID token) {
        return jdbc.query("""
                UPDATE order_confirmation_outbox
                SET claim_token = ?, available_at = CURRENT_TIMESTAMP + INTERVAL '2 minutes'
                WHERE order_id = ? AND sent_at IS NULL AND failed_at IS NULL
                    AND available_at <= CURRENT_TIMESTAMP
                RETURNING recipient
                """, (row, index) -> new OrderPlacedEvent(id, row.getString("recipient")), token, id)
                .stream().findFirst();
    }

    public boolean markSent(UUID id, UUID token) {
        return jdbc.update("""
                UPDATE order_confirmation_outbox SET sent_at = CURRENT_TIMESTAMP, claim_token = NULL
                WHERE order_id = ? AND claim_token = ?
                """, id, token) == 1;
    }

    public boolean markFailed(UUID id, UUID token, String failureType) {
        return jdbc.update("""
                UPDATE order_confirmation_outbox
                SET failure_type = ?, failures = failures + 1, claim_token = NULL,
                    available_at = CURRENT_TIMESTAMP + INTERVAL '30 seconds' * power(2, failures),
                    failed_at = CASE WHEN failures + 1 >= 5 THEN CURRENT_TIMESTAMP END
                WHERE order_id = ? AND claim_token = ?
                """, failureType, id, token) == 1;
    }
}
