-- Existing orders have no verified token identity. Only support can inspect them.
ALTER TABLE orders
    ADD COLUMN customer_issuer TEXT,
    ADD COLUMN customer_subject TEXT,
    ADD CONSTRAINT order_owner_pair CHECK ((customer_issuer IS NULL) = (customer_subject IS NULL));
