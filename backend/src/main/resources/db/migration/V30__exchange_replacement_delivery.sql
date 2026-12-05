ALTER TABLE order_exchange
  ADD COLUMN replacement_shipper_id BIGINT REFERENCES app_user(id),
  ADD COLUMN replacement_promised_date DATE,
  ADD COLUMN replacement_revised_eta DATE,
  ADD COLUMN replacement_revision_reason VARCHAR(500);

CREATE INDEX ix_exchange_open_replacement_shipper ON order_exchange(replacement_shipper_id, id DESC)
  WHERE status = 'APPROVED' AND replacement_shipper_id IS NOT NULL;
