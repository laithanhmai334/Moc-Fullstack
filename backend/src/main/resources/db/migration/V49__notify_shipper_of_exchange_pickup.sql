CREATE FUNCTION notify_shipper_of_exchange_pickup() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind)
    VALUES (NEW.order_id, NEW.id, 'SHIPPER', NEW.return_shipper_id, 'EXCHANGE_PICKUP_ASSIGNED');
  RETURN NEW;
END;
$$;

CREATE TRIGGER shipper_exchange_pickup_notification
  AFTER UPDATE OF return_shipper_id, return_pickup_date ON order_exchange
  FOR EACH ROW WHEN (
    NEW.status = 'APPROVED'
    AND NEW.return_picked_up_at IS NULL
    AND NEW.return_shipper_id IS NOT NULL
    AND (NEW.return_shipper_id IS DISTINCT FROM OLD.return_shipper_id
      OR NEW.return_pickup_date IS DISTINCT FROM OLD.return_pickup_date)
  )
  EXECUTE FUNCTION notify_shipper_of_exchange_pickup();

-- Recover the latest pickup assignment for each exchange still awaiting pickup.
INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind, created_at)
SELECT x.order_id, x.id, 'SHIPPER', x.return_shipper_id, 'EXCHANGE_PICKUP_ASSIGNED',
       COALESCE(latest.created_at, x.requested_at)
FROM order_exchange x
LEFT JOIN LATERAL (
  SELECT n.created_at FROM order_notification n
  WHERE n.exchange_id=x.id AND n.audience='ADMIN' AND n.kind='EXCHANGE_PICKUP_ASSIGNED'
  ORDER BY n.id DESC LIMIT 1
) latest ON TRUE
WHERE x.status='APPROVED' AND x.return_picked_up_at IS NULL AND x.return_shipper_id IS NOT NULL
ORDER BY COALESCE(latest.created_at, x.requested_at), x.id;
