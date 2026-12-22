CREATE TABLE cod_handover_event (
  order_id BIGINT NOT NULL REFERENCES order_delivery(order_id) ON DELETE CASCADE,
  revision INTEGER NOT NULL CHECK (revision > 0),
  status VARCHAR(20) NOT NULL CHECK (status IN ('SUBMITTED', 'DISCREPANCY', 'RECEIVED')),
  amount BIGINT NOT NULL CHECK (amount >= 0),
  note VARCHAR(500) NOT NULL,
  actor_id BIGINT NOT NULL REFERENCES app_user(id),
  recorded_at TIMESTAMPTZ NOT NULL DEFAULT statement_timestamp(),
  PRIMARY KEY (order_id, revision),
  CHECK (status <> 'DISCREPANCY' OR length(trim(note)) > 0)
);
