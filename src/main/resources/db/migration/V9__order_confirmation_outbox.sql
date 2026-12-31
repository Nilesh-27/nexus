CREATE TABLE order_confirmation_outbox (
    order_id UUID PRIMARY KEY REFERENCES orders(id) ON DELETE CASCADE,
    recipient VARCHAR(254) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    available_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    claim_token UUID,
    failures INTEGER NOT NULL DEFAULT 0 CHECK (failures >= 0),
    sent_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,
    CHECK (sent_at IS NULL OR failed_at IS NULL)
);

CREATE INDEX idx_order_confirmation_due
    ON order_confirmation_outbox (available_at, order_id)
    WHERE sent_at IS NULL AND failed_at IS NULL;
