CREATE TABLE inventory (
    id UUID PRIMARY KEY,
    product_id UUID NOT NULL REFERENCES products(id),
    warehouse_code VARCHAR(64) NOT NULL CHECK (length(trim(warehouse_code)) > 0),
    on_hand BIGINT NOT NULL CHECK (on_hand >= 0),
    reserved BIGINT NOT NULL CHECK (reserved BETWEEN 0 AND on_hand),
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (product_id, warehouse_code)
);
