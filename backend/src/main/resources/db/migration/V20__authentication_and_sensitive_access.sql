CREATE TABLE auth_attempt_window (
  bucket VARCHAR(80) PRIMARY KEY,
  hits INTEGER NOT NULL,
  expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_auth_attempt_expiry ON auth_attempt_window (expires_at);

ALTER TABLE app_user ADD COLUMN admin_totp_last_step BIGINT;
ALTER TABLE auth_session ADD COLUMN mfa_verified BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE refund_access_event (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_id BIGINT NOT NULL REFERENCES app_user(id),
  order_id BIGINT NOT NULL REFERENCES shop_order(id),
  action VARCHAR(30) NOT NULL CHECK (action IN ('BANK_DETAILS','EVIDENCE')),
  file_id BIGINT,
  accessed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
