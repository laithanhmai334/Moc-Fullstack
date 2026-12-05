
CREATE TABLE moc_delivery_promise (
  order_id BIGINT PRIMARY KEY REFERENCES shop_order(id),
  min_days INTEGER NOT NULL CHECK (min_days >= 0),
  max_days INTEGER NOT NULL CHECK (max_days >= min_days),
  revised_eta DATE,
  revision_reason VARCHAR(500)
);

CREATE TABLE moc_delivery_attempt (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id BIGINT NOT NULL REFERENCES moc_delivery_promise(order_id),
  attempted_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  outcome VARCHAR(32) NOT NULL,
  note VARCHAR(500) NOT NULL
);
CREATE INDEX idx_moc_attempt_order ON moc_delivery_attempt(order_id,id);

CREATE TABLE moc_late_voucher (
  source_order_id BIGINT PRIMARY KEY REFERENCES moc_delivery_promise(order_id),
  user_id BIGINT NOT NULL REFERENCES app_user(id),
  expires_at TIMESTAMPTZ NOT NULL DEFAULT (CURRENT_TIMESTAMP + INTERVAL '30 days'),
  redeemed_order_id BIGINT UNIQUE REFERENCES shop_order(id)
);

CREATE VIEW moc_delivery_dates AS
SELECT d.*, o.status, o.user_id,
       base_day + min_days AS eta_from,
       base_day + max_days AS promised_date,
       ((base_day + max_days + 1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh') AS deadline
FROM moc_delivery_promise d
JOIN shop_order o ON o.id=d.order_id
JOIN order_payment p ON p.order_id=o.id
CROSS JOIN LATERAL (
  SELECT (CASE WHEN p.method='COD' THEN o.created_at
               WHEN p.status='PAID' THEN p.paid_at END
         AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS base_day
) anchor;
