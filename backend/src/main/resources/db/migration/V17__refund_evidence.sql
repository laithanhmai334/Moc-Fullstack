CREATE TABLE order_return_evidence (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id BIGINT NOT NULL REFERENCES order_return(order_id) ON DELETE CASCADE,
  media_type VARCHAR(32) NOT NULL CHECK (media_type IN ('image/jpeg','image/png','video/mp4','video/webm')),
  content BYTEA NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 20971520)
);
CREATE INDEX idx_return_evidence_order ON order_return_evidence(order_id);
