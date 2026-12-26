CREATE TABLE reservation_receipts (
    idempotency_key UUID PRIMARY KEY,
    product_id UUID NOT NULL,
    warehouse_code VARCHAR(64) NOT NULL,
    quantity BIGINT NOT NULL CHECK (quantity > 0),
    on_hand BIGINT,
    reserved BIGINT,
    CHECK ((on_hand IS NULL AND reserved IS NULL) OR
           (on_hand IS NOT NULL AND reserved IS NOT NULL AND reserved BETWEEN quantity AND on_hand))
);
