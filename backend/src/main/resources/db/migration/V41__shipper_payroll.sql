CREATE TABLE shipper_payroll (
  shipper_id BIGINT NOT NULL REFERENCES app_user(id),
  period_start DATE NOT NULL CHECK (EXTRACT(DAY FROM period_start) = 1),
  base_pay BIGINT NOT NULL CHECK (base_pay BETWEEN 0 AND 1000000000),
  per_delivery_pay BIGINT NOT NULL CHECK (per_delivery_pay BETWEEN 0 AND 10000000),
  revision BIGINT NOT NULL CHECK (revision > 0),
  paid_delivery_count BIGINT CHECK (paid_delivery_count >= 0),
  paid_at TIMESTAMP WITH TIME ZONE,
  paid_by BIGINT REFERENCES app_user(id),
  PRIMARY KEY (shipper_id, period_start),
  CHECK ((paid_at IS NULL) = (paid_by IS NULL)),
  CHECK ((paid_at IS NULL) = (paid_delivery_count IS NULL))
);

CREATE INDEX idx_delivery_payroll_completed ON order_delivery(shipper_id, completed_at)
  WHERE status = 'DELIVERED';
