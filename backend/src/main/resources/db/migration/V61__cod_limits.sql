-- A null shipper is the shared default. An override is a complete, independent policy.
CREATE TABLE cod_policy (
  shipper_id bigint UNIQUE REFERENCES app_user(id) ON DELETE CASCADE,
  limit_hours integer NOT NULL CHECK (limit_hours BETWEEN 1 AND 8760),
  limit_amount bigint NOT NULL CHECK (limit_amount BETWEEN 1 AND 9007199254740991),
  remind_hours integer NOT NULL CHECK (remind_hours BETWEEN 1 AND 8760),
  warn_hours integer NOT NULL CHECK (warn_hours BETWEEN remind_hours AND 8760),
  warn_amount bigint NOT NULL CHECK (warn_amount BETWEEN 1 AND 9007199254740991),
  escalate_hours integer NOT NULL CHECK (escalate_hours BETWEEN 1 AND 8760),
  review_hours integer NOT NULL CHECK (review_hours BETWEEN 1 AND 8760),
  discrepancy_hours integer NOT NULL CHECK (discrepancy_hours BETWEEN 1 AND 8760),
  changed_by bigint REFERENCES app_user(id) ON DELETE SET NULL,
  changed_at timestamptz NOT NULL DEFAULT statement_timestamp()
);
CREATE UNIQUE INDEX cod_policy_default ON cod_policy ((true)) WHERE shipper_id IS NULL;
INSERT INTO cod_policy(limit_hours,limit_amount,remind_hours,warn_hours,warn_amount,
                       escalate_hours,review_hours,discrepancy_hours)
VALUES (24,5000000,12,20,3000000,48,4,24);

CREATE INDEX cod_delivery_shipper ON order_delivery(shipper_id, order_id)
  WHERE status='DELIVERED' AND cod_collected>0;

-- Each SUBMITTED interval ends at the next admin decision. Repeated submissions
-- neither restart the clock nor undo the last cumulative receipt.
CREATE VIEW cod_outstanding AS
SELECT d.shipper_id,d.order_id,coalesce(last_event.status,'PENDING') AS status,
       coalesce(last_event.revision,0) AS revision,last_event.recorded_at,
       greatest(0,d.cod_collected-coalesce(history.received,0)) AS balance,
       greatest(interval '0',statement_timestamp()-d.completed_at
          -coalesce(history.paused,interval '0')) AS held
FROM order_delivery d
LEFT JOIN LATERAL (
  SELECT e.status,e.revision,e.recorded_at FROM cod_handover_event e
  WHERE e.order_id=d.order_id ORDER BY e.revision DESC LIMIT 1
) last_event ON true
LEFT JOIN LATERAL (
  SELECT sum(coalesce(reply.recorded_at,statement_timestamp())-sent.recorded_at) AS paused,
         (array_agg(reply.amount ORDER BY reply.revision DESC)
            FILTER (WHERE reply.status='DISCREPANCY'))[1] AS received
  FROM cod_handover_event sent LEFT JOIN cod_handover_event reply
    ON reply.order_id=sent.order_id AND reply.revision=sent.revision+1
  WHERE sent.order_id=d.order_id AND sent.status='SUBMITTED'
) history ON true
WHERE d.status='DELIVERED' AND d.cod_collected>0
  AND coalesce(last_event.status,'PENDING') IN ('PENDING','SUBMITTED','DISCREPANCY');

CREATE VIEW cod_shipper_status AS
SELECT u.id AS shipper_id,u.name,p.shipper_id IS NOT NULL AS custom,
       p.limit_hours,p.limit_amount,p.remind_hours,p.warn_hours,p.warn_amount,
       p.escalate_hours,p.review_hours,p.discrepancy_hours,
       totals.balance,totals.awaiting,totals.oldest,totals.order_id,
       totals.balance>=p.limit_amount AS amount_blocked,
       totals.oldest>=make_interval(hours=>p.limit_hours) AS time_blocked
FROM app_user u
JOIN LATERAL (
  SELECT * FROM cod_policy WHERE shipper_id=u.id OR shipper_id IS NULL
  ORDER BY shipper_id NULLS LAST LIMIT 1
) p ON true
CROSS JOIN LATERAL (
  SELECT coalesce(sum(balance),0)::bigint AS balance,
         coalesce(sum(balance) FILTER (WHERE status='SUBMITTED'),0)::bigint AS awaiting,
         coalesce(max(held) FILTER (WHERE balance>0),interval '0') AS oldest,
         (array_agg(order_id ORDER BY held DESC,order_id) FILTER (WHERE balance>0))[1] AS order_id
  FROM cod_outstanding WHERE shipper_id=u.id
) totals
WHERE u.role='SHIPPER';

-- Dedupe even with multiple scheduler instances, without marking other inbox items.
ALTER TABLE order_notification ADD COLUMN cod_revision integer;
CREATE UNIQUE INDEX cod_alert_once ON order_notification(order_id,audience,kind,cod_revision)
  WHERE cod_revision IS NOT NULL;

-- Elapsed working time on a daily 08:00–17:00 Vietnam reconciliation schedule.
CREATE FUNCTION cod_work_clock(at_time timestamptz) RETURNS interval
LANGUAGE sql IMMUTABLE STRICT AS $$
  SELECT (t::date-date '2000-01-01')*interval '9 hours'
       + greatest(interval '0',least(interval '9 hours',t::time-time '08:00'))
  FROM (SELECT at_time AT TIME ZONE 'Asia/Ho_Chi_Minh' AS t) local_time
$$;
