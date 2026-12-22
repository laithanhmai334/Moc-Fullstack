CREATE TABLE staff_exit (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  role text NOT NULL CHECK (role IN ('EMPLOYEE','SHIPPER')),
  admin_id bigint NOT NULL REFERENCES app_user(id),
  ended_at timestamptz NOT NULL DEFAULT statement_timestamp()
);
CREATE INDEX staff_exit_user ON staff_exit(user_id,ended_at DESC);
