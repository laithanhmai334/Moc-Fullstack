ALTER TABLE order_exchange ADD COLUMN return_shipper_id BIGINT REFERENCES app_user(id);

CREATE INDEX ix_exchange_open_pickup_shipper ON order_exchange(return_shipper_id, id DESC)
  WHERE status='APPROVED' AND return_picked_up_at IS NULL;
