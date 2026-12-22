CREATE TABLE sepay_external_refund (
  reference VARCHAR(100) PRIMARY KEY,
  order_id BIGINT NOT NULL REFERENCES sepay_va_order(order_id) ON DELETE CASCADE,
  amount BIGINT NOT NULL CHECK (amount > 0),
  note VARCHAR(500) NOT NULL CHECK (length(trim(note)) > 0),
  recorded_by BIGINT NOT NULL REFERENCES app_user(id),
  recorded_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp()
);
CREATE INDEX ix_sepay_external_refund_order ON sepay_external_refund(order_id);

ALTER TABLE sepay_va_refund
  ADD COLUMN queued_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp();
