ALTER TABLE order_exchange
  ADD COLUMN rejected_return_pending BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN rejected_returned_at TIMESTAMPTZ,
  ADD COLUMN rejected_returned_by BIGINT REFERENCES app_user(id),
  ADD COLUMN rejected_return_note VARCHAR(1000),
  ADD COLUMN pickup_failure_note VARCHAR(500),
  ADD COLUMN replacement_failure_note VARCHAR(500),
  ADD CONSTRAINT ck_rejected_exchange_return CHECK (
    (NOT rejected_return_pending OR
      (status = 'REJECTED' AND return_picked_up_at IS NOT NULL AND rejected_returned_at IS NULL))
    AND ((rejected_returned_at IS NULL) = (rejected_returned_by IS NULL))
  );
