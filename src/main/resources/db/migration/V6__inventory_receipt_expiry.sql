-- Existing receipts have no historical timestamp. Start their retention window now.
ALTER TABLE inventory_receipts
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN expires_at TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '168 hours'),
    ADD CONSTRAINT positive_receipt_lifetime CHECK (expires_at > created_at);

CREATE INDEX idx_inventory_receipts_expiry
    ON inventory_receipts (expires_at, idempotency_key) WHERE reserved IS NOT NULL;
