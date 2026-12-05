ALTER TABLE order_delivery
  ADD COLUMN failure_kind VARCHAR(30) CHECK (failure_kind IN
    ('SHIPPER_UNABLE','SHIPPER_ACCIDENT','CUSTOMER_RESCHEDULED','CUSTOMER_UNREACHABLE')),
  ADD COLUMN redelivery_date DATE;

ALTER TABLE sepay_va_refund ADD COLUMN next_check TIMESTAMP WITH TIME ZONE;
CREATE INDEX ix_sepay_va_refund_due ON sepay_va_refund(next_check) WHERE status IN ('NEW','pending');
