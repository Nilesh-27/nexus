CREATE TABLE products (
    id UUID PRIMARY KEY,
    sku VARCHAR(64) NOT NULL,
    name VARCHAR(150) NOT NULL,
    description TEXT,
    unit_price NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'EUR',
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT chk_products_sku_not_blank
        CHECK (LENGTH(TRIM(sku)) > 0),

    CONSTRAINT chk_products_name_not_blank
        CHECK (LENGTH(TRIM(name)) > 0),

    CONSTRAINT chk_products_price_non_negative
        CHECK (unit_price >= 0),

    CONSTRAINT chk_products_currency_format
        CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE UNIQUE INDEX uk_products_sku_ci
    ON products (LOWER(sku));

CREATE INDEX idx_products_active_name
    ON products (active, name);
