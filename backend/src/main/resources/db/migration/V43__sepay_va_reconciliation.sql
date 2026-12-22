ALTER TABLE sepay_va_order
  DROP CONSTRAINT sepay_va_order_check,
  ADD CONSTRAINT sepay_va_paid_nonnegative CHECK (paid_amount >= 0),
  ADD COLUMN manual_check_pending BOOLEAN NOT NULL DEFAULT FALSE,
  ADD COLUMN manual_check_at TIMESTAMPTZ,
  ADD COLUMN manual_check_by BIGINT REFERENCES app_user(id);
