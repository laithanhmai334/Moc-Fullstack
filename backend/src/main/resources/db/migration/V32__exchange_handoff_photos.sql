CREATE TABLE order_exchange_handoff_photo (
  exchange_id BIGINT NOT NULL REFERENCES order_exchange(id) ON DELETE CASCADE,
  kind VARCHAR(8) NOT NULL CHECK (kind IN ('pickup','delivery')),
  content BYTEA NOT NULL,
  PRIMARY KEY (exchange_id, kind)
);
