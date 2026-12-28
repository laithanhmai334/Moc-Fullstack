-- Every zone uses the end of the expected delivery day in Vietnam.
-- A trip started after that day is due at the end of its starting day.
CREATE OR REPLACE VIEW parcel_clock AS
WITH times AS (
 SELECT d.order_id,d.shipper_id,d.explained,d.alert_level,
 coalesce(d.extended_until,
   (greatest(coalesce(greatest(p.revised_eta,d.redelivery_date),p.promised_date),
     (d.started_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date)+1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh') AS due
 FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
 LEFT JOIN moc_delivery_dates p ON p.order_id=d.order_id
 WHERE o.status='SHIPPING' AND d.status='OUT_FOR_DELIVERY' AND d.custody='WITH_SHIPPER'
)
SELECT *,CASE WHEN NOT explained AND statement_timestamp()>=due+interval '30 minutes' THEN 4
 WHEN statement_timestamp()>=due THEN 3
 WHEN statement_timestamp()>=due-interval '1 hour' THEN 2
 WHEN statement_timestamp()>=due-interval '2 hours' THEN 1 ELSE 0 END AS stage
FROM times;

-- Let reminders fire again for parcels that are no longer overdue.
UPDATE order_delivery d SET alert_level=p.stage FROM parcel_clock p
WHERE p.order_id=d.order_id AND p.stage<3 AND d.alert_level>p.stage;
