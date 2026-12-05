ALTER TABLE order_exchange
  DROP CONSTRAINT order_exchange_status_check,
  ADD CONSTRAINT order_exchange_status_check
    CHECK (status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'COMPLETED', 'CANCELLED')),
  ADD COLUMN return_picked_up_at TIMESTAMP WITH TIME ZONE,
  ADD COLUMN return_inspected_at TIMESTAMP WITH TIME ZONE,
  ADD CONSTRAINT ck_order_exchange_inspection CHECK (
    return_inspected_at IS NULL OR return_picked_up_at IS NOT NULL
  );
