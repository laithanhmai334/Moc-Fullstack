CREATE FUNCTION notify_shipper_of_replacement_reschedule() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind)
    VALUES (NEW.order_id, NEW.id, 'SHIPPER', NEW.replacement_shipper_id, 'EXCHANGE_REPLACEMENT_RESCHEDULED');
  RETURN NEW;
END;
$$;

CREATE TRIGGER shipper_replacement_reschedule_notification
  AFTER UPDATE OF replacement_revised_eta ON order_exchange
  FOR EACH ROW WHEN (
    NEW.replacement_shipper_id IS NOT NULL
    AND NEW.replacement_shipper_id = OLD.replacement_shipper_id
    AND NEW.replacement_revised_eta IS DISTINCT FROM OLD.replacement_revised_eta
  )
  EXECUTE FUNCTION notify_shipper_of_replacement_reschedule();
