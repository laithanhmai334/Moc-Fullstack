ALTER TABLE order_delivery DROP CONSTRAINT order_delivery_failure_kind_check;
ALTER TABLE order_delivery ADD CONSTRAINT order_delivery_failure_kind_check
 CHECK (failure_kind IN ('SHIPPER_PICKUP_UNABLE','SHIPPER_UNABLE','SHIPPER_ACCIDENT',
  'CUSTOMER_RESCHEDULED','CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED'));
