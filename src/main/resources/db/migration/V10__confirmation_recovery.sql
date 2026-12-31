ALTER TABLE order_confirmation_outbox ADD COLUMN failure_type TEXT;
CREATE INDEX idx_confirmation_dead_letters ON order_confirmation_outbox (failed_at, order_id)
    WHERE failed_at IS NOT NULL AND sent_at IS NULL;

CREATE TABLE confirmation_recovery_audit (
    order_id UUID NOT NULL,
    failed_at TIMESTAMPTZ NOT NULL,
    failure_type TEXT,
    failures INTEGER NOT NULL,
    requested_by TEXT NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    duplicate_risk_accepted BOOLEAN NOT NULL,
    PRIMARY KEY (order_id, failed_at)
);
