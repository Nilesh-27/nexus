ALTER TABLE reservation_receipts RENAME TO inventory_receipts;

-- All receipts created before this migration were reservations.
ALTER TABLE inventory_receipts
    ADD COLUMN operation_type VARCHAR(7) NOT NULL DEFAULT 'RESERVE'
        CHECK (operation_type IN ('RECEIVE', 'RESERVE', 'RELEASE'));

ALTER TABLE inventory_receipts
    ALTER COLUMN operation_type DROP DEFAULT,
    DROP CONSTRAINT reservation_receipts_check,
    ADD CONSTRAINT valid_inventory_receipt CHECK (
        (on_hand IS NULL AND reserved IS NULL) OR
        (on_hand IS NOT NULL AND reserved IS NOT NULL
         AND reserved BETWEEN 0 AND on_hand
         AND CASE operation_type
             WHEN 'RESERVE' THEN reserved >= quantity
             ELSE on_hand - reserved >= quantity
         END)
    );
