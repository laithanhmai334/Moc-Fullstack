ALTER TABLE order_notification ADD COLUMN category TEXT NOT NULL DEFAULT 'ORDER'
  CHECK (category IN ('ORDER', 'REVIEW'));

CREATE INDEX order_notification_admin_category ON order_notification(category, id DESC) WHERE audience = 'ADMIN';

-- V45 recorded deliveries for owners only. Recover the missed admin notifications.
INSERT INTO order_notification(order_id, audience, kind, created_at)
SELECT order_id, 'ADMIN', kind, created_at
FROM order_notification
WHERE audience='OWNER' AND kind='ORDER_DELIVERED'
ORDER BY id;

-- V45 used the assignment kind for date-only changes as well.
WITH replacement_history AS (
  SELECT id, shipper_id, lag(shipper_id) OVER (PARTITION BY exchange_id ORDER BY id) AS previous_shipper
  FROM order_notification
  WHERE audience='SHIPPER' AND kind='EXCHANGE_REPLACEMENT_ASSIGNED'
)
UPDATE order_notification n SET kind='EXCHANGE_REPLACEMENT_RESCHEDULED'
FROM replacement_history h WHERE h.id=n.id AND h.shipper_id=h.previous_shipper;

CREATE OR REPLACE FUNCTION notify_order_status() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.id, 'ADMIN', 'ORDER_PLACED'), (NEW.id, 'OWNER', 'ORDER_PLACED');
  ELSIF NEW.status IS DISTINCT FROM OLD.status THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.id, 'OWNER', 'ORDER_' || NEW.status);
    -- A shipper can start again without changing shop_order.status.
    IF NEW.status <> 'SHIPPING' OR NOT EXISTS (SELECT 1 FROM order_delivery WHERE order_id=NEW.id) THEN
      INSERT INTO order_notification(order_id, audience, kind)
        VALUES (NEW.id, 'ADMIN', 'ORDER_' || NEW.status);
    END IF;
  ELSIF OLD.user_id IS NULL AND NEW.user_id IS NOT NULL THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.id, 'ADMIN', 'ORDER_CLAIMED');
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER order_status_notification ON shop_order;
CREATE TRIGGER order_status_notification AFTER INSERT OR UPDATE OF status, user_id ON shop_order
  FOR EACH ROW EXECUTE FUNCTION notify_order_status();

CREATE OR REPLACE FUNCTION notify_order_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.status = 'REPORTED' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'ADMIN', 'PAYMENT_REPORTED');
  ELSIF NEW.status = 'PAID' AND NEW.method <> 'COD' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'PAYMENT_PAID'), (NEW.order_id, 'ADMIN', 'PAYMENT_PAID');
  END IF;
  RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION notify_order_delivery() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.status = 'ASSIGNED' AND (TG_OP = 'INSERT' OR
      NEW.shipper_id IS DISTINCT FROM OLD.shipper_id OR OLD.status = 'FAILED') THEN
    INSERT INTO order_notification(order_id, audience, shipper_id, kind)
      VALUES (NEW.order_id, 'SHIPPER', NEW.shipper_id, 'DELIVERY_ASSIGNED');
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'DELIVERY_ASSIGNED'), (NEW.order_id, 'ADMIN', 'DELIVERY_ASSIGNED');
  ELSIF NEW.status = 'OUT_FOR_DELIVERY' AND OLD.status <> 'OUT_FOR_DELIVERY' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'ADMIN', 'ORDER_SHIPPING');
  ELSIF NEW.status = 'FAILED' AND OLD.status <> 'FAILED'
      AND NEW.failure_kind IS DISTINCT FROM 'CUSTOMER_UNREACHABLE' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'DELIVERY_FAILED'), (NEW.order_id, 'ADMIN', 'DELIVERY_REASSIGN');
  ELSIF NEW.failure_kind = 'CUSTOMER_RESCHEDULED' AND OLD.status = 'OUT_FOR_DELIVERY' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'DELIVERY_RESCHEDULED'), (NEW.order_id, 'ADMIN', 'DELIVERY_RESCHEDULED');
  END IF;
  RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION notify_order_exchange() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' OR NEW.status IS DISTINCT FROM OLD.status THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_' || NEW.status),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_' || NEW.status);
    IF TG_OP = 'INSERT' THEN RETURN NEW; END IF;
  END IF;

  IF NEW.return_shipper_id IS NOT NULL AND (NEW.return_shipper_id IS DISTINCT FROM OLD.return_shipper_id
      OR NEW.return_pickup_date IS DISTINCT FROM OLD.return_pickup_date) THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_PICKUP_ASSIGNED'),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_PICKUP_ASSIGNED');
  END IF;

  IF NEW.return_picked_up_at IS NOT NULL AND OLD.return_picked_up_at IS NULL THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_PICKED_UP'),
             (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_PICKED_UP');
  END IF;
  IF NEW.return_inspected_at IS NOT NULL AND OLD.return_inspected_at IS NULL THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_REPLACEMENT_PENDING'),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_INSPECTED');
  END IF;

  IF NEW.replacement_shipper_id IS NOT NULL AND NEW.replacement_shipper_id IS DISTINCT FROM OLD.replacement_shipper_id THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind)
      VALUES (NEW.order_id, NEW.id, 'SHIPPER', NEW.replacement_shipper_id, 'EXCHANGE_REPLACEMENT_ASSIGNED');
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_REPLACEMENT_ASSIGNED'),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_REPLACEMENT_ASSIGNED');
  ELSIF NEW.replacement_revised_eta IS DISTINCT FROM OLD.replacement_revised_eta THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_REPLACEMENT_RESCHEDULED'),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_REPLACEMENT_RESCHEDULED');
  END IF;
  RETURN NEW;
END;
$$;

CREATE FUNCTION notify_review_change() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
  event_kind TEXT;
BEGIN
  IF TG_OP = 'INSERT' THEN
    event_kind := CASE WHEN NEW.visible THEN 'REVIEW_SUBMITTED' ELSE 'REVIEW_PENDING' END;
  ELSIF NEW.visible IS DISTINCT FROM OLD.visible THEN
    event_kind := CASE WHEN NEW.visible THEN 'REVIEW_VISIBLE' ELSE 'REVIEW_HIDDEN' END;
  ELSE
    RETURN NEW;
  END IF;
  INSERT INTO order_notification(order_id, audience, category, kind)
    VALUES (NEW.order_id, 'ADMIN', 'REVIEW', event_kind), (NEW.order_id, 'OWNER', 'REVIEW', event_kind);
  RETURN NEW;
END;
$$;

CREATE TRIGGER review_change_notification AFTER INSERT OR UPDATE OF visible ON verified_order_review
  FOR EACH ROW EXECUTE FUNCTION notify_review_change();

CREATE FUNCTION notify_delivery_schedule() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
    VALUES (NEW.order_id, 'ADMIN', 'DELIVERY_ETA_CHANGED'), (NEW.order_id, 'OWNER', 'DELIVERY_ETA_CHANGED');
  RETURN NEW;
END;
$$;

CREATE TRIGGER delivery_schedule_notification AFTER UPDATE OF revised_eta, revision_reason ON moc_delivery_promise
  FOR EACH ROW WHEN (OLD.revised_eta IS DISTINCT FROM NEW.revised_eta OR OLD.revision_reason IS DISTINCT FROM NEW.revision_reason)
  EXECUTE FUNCTION notify_delivery_schedule();

CREATE FUNCTION notify_cod_handover() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
    VALUES (NEW.order_id, 'ADMIN', 'COD_' || NEW.status);
  RETURN NEW;
END;
$$;

CREATE TRIGGER cod_handover_notification AFTER INSERT ON cod_handover_event
  FOR EACH ROW EXECUTE FUNCTION notify_cod_handover();

CREATE FUNCTION notify_payment_exception() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
    VALUES (NEW.order_id, 'ADMIN', 'PAYMENT_EXCEPTION');
  RETURN NEW;
END;
$$;

CREATE TRIGGER sepay_checkout_exception_notification AFTER UPDATE OF requires_review ON sepay_attempt
  FOR EACH ROW WHEN (NEW.requires_review AND OLD.requires_review IS DISTINCT FROM NEW.requires_review)
  EXECUTE FUNCTION notify_payment_exception();

CREATE TRIGGER sepay_va_exception_notification AFTER UPDATE OF paid_amount ON sepay_va_order
  FOR EACH ROW WHEN (NEW.paid_amount > 0 AND NEW.paid_amount <> NEW.amount AND OLD.paid_amount IS DISTINCT FROM NEW.paid_amount)
  EXECUTE FUNCTION notify_payment_exception();
