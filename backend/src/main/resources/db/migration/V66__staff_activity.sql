CREATE TABLE staff_activity (
  id bigserial PRIMARY KEY,
  happened_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  actor_id bigint NOT NULL,
  actor_name text NOT NULL,
  actor_role text NOT NULL,
  action text NOT NULL CHECK (action IN ('CONFIRM','CANCEL','PRICE')),
  target_id bigint NOT NULL,
  detail text NOT NULL
);
CREATE INDEX staff_activity_period ON staff_activity(happened_at DESC,id DESC);
CREATE UNIQUE INDEX staff_activity_order ON staff_activity(target_id,action) WHERE action IN ('CONFIRM','CANCEL');
