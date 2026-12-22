ALTER TABLE order_delivery
 ADD COLUMN custody text NOT NULL DEFAULT 'AT_WAREHOUSE'
 CHECK(custody IN ('AT_WAREHOUSE','WITH_SHIPPER','RETURN_REQUESTED','RETURN_PENDING',
   'TRANSFER_PENDING','DELIVERED','LOST','DAMAGED')),
 ADD COLUMN parcel_revision bigint NOT NULL DEFAULT 0,
 ADD COLUMN successor bigint REFERENCES app_user(id),
 ADD COLUMN released boolean NOT NULL DEFAULT false,
 ADD COLUMN accepted boolean NOT NULL DEFAULT false,
 ADD COLUMN extended_until timestamptz,
 ADD COLUMN explained boolean NOT NULL DEFAULT false,
 ADD COLUMN alert_level integer NOT NULL DEFAULT 0,
 ADD CHECK ((custody='TRANSFER_PENDING')=(successor IS NOT NULL)),
 ADD CHECK (successor<>shipper_id);

UPDATE order_delivery d SET custody=CASE
 WHEN d.status='DELIVERED' THEN 'DELIVERED'
 WHEN o.stock_returned_at IS NOT NULL THEN 'AT_WAREHOUSE'
 WHEN d.status='OUT_FOR_DELIVERY' OR d.failure_kind='CUSTOMER_RESCHEDULED'
 OR (d.status='FAILED' AND d.failure_kind IS DISTINCT FROM 'SHIPPER_PICKUP_UNABLE')
 THEN 'WITH_SHIPPER' ELSE 'AT_WAREHOUSE' END
FROM shop_order o WHERE o.id=d.order_id;

CREATE TABLE parcel_event (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 order_id bigint NOT NULL REFERENCES order_delivery(order_id) ON DELETE CASCADE,
 revision bigint NOT NULL,
 actor bigint NOT NULL REFERENCES app_user(id),
 holder bigint NOT NULL REFERENCES app_user(id),
 target bigint REFERENCES app_user(id),
 action text NOT NULL, note varchar(500) NOT NULL,
 photo bytea, created_at timestamptz NOT NULL DEFAULT statement_timestamp(),
 UNIQUE(order_id,revision)
);

CREATE VIEW parcel_clock AS
WITH times AS (
 SELECT d.order_id,d.shipper_id,d.explained,d.alert_level,
 coalesce(d.extended_until,CASE WHEN p.max_days>2 THEN
   coalesce((greatest(p.revised_eta,d.redelivery_date)+1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh',p.deadline)
   ELSE d.started_at + interval '4 hours' END) AS due
 FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
 LEFT JOIN moc_delivery_dates p ON p.order_id=d.order_id
 WHERE o.status='SHIPPING' AND d.status='OUT_FOR_DELIVERY' AND d.custody='WITH_SHIPPER'
)
SELECT *,CASE WHEN NOT explained AND statement_timestamp()>=due+interval '30 minutes' THEN 4
 WHEN statement_timestamp()>=due THEN 3
 WHEN statement_timestamp()>=due-interval '1 hour' THEN 2
 WHEN statement_timestamp()>=due-interval '2 hours' THEN 1 ELSE 0 END AS stage
FROM times;

CREATE FUNCTION parcel_revision_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 NEW.parcel_revision:=OLD.parcel_revision+1;
 IF NEW.started_at IS DISTINCT FROM OLD.started_at OR NEW.extended_until IS DISTINCT FROM OLD.extended_until THEN
   NEW.explained:=false;
   NEW.alert_level:=0;
   IF NEW.started_at IS DISTINCT FROM OLD.started_at THEN NEW.extended_until:=NULL; END IF;
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER parcel_revision_change BEFORE UPDATE OF status,custody,extended_until,explained,released,accepted
 ON order_delivery FOR EACH ROW EXECUTE FUNCTION parcel_revision_change();
