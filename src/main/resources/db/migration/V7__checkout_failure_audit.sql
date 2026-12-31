-- An unsuccessful checkout may never have a committed order to reference.
CREATE TABLE checkout_failure_audit (
    attempt_id UUID PRIMARY KEY,
    reason TEXT NOT NULL CHECK (length(trim(reason)) > 0),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
