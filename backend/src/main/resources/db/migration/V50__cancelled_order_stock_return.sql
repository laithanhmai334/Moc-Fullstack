ALTER TABLE shop_order
  ADD COLUMN cancellation_reason VARCHAR(32),
  ADD COLUMN cancelled_by BIGINT REFERENCES app_user(id),
  ADD COLUMN cancellation_note VARCHAR(500),
  ADD COLUMN stock_return_pending BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN stock_returned_at TIMESTAMPTZ,
  ADD COLUMN stock_returned_by BIGINT REFERENCES app_user(id),
  ADD COLUMN stock_return_note VARCHAR(500),
  ADD CONSTRAINT ck_order_stock_return CHECK (
    (NOT stock_return_pending OR (status = 'CANCELLED' AND stock_returned_at IS NULL))
    AND ((stock_returned_at IS NULL) = (stock_returned_by IS NULL))
  );
