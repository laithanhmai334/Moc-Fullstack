CREATE TABLE order_notification (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id BIGINT NOT NULL REFERENCES shop_order(id) ON DELETE CASCADE,
  exchange_id BIGINT REFERENCES order_exchange(id) ON DELETE CASCADE,
  audience TEXT NOT NULL CHECK (audience IN ('OWNER', 'ADMIN', 'SHIPPER')),
  shipper_id BIGINT,
  kind TEXT NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
  CHECK ((audience = 'SHIPPER') = (shipper_id IS NOT NULL))
);

CREATE INDEX order_notification_owner ON order_notification(order_id, id DESC) WHERE audience = 'OWNER';
CREATE INDEX order_notification_admin ON order_notification(id DESC) WHERE audience = 'ADMIN';
CREATE INDEX order_notification_shipper ON order_notification(shipper_id, id DESC) WHERE audience = 'SHIPPER';

CREATE TABLE order_notification_read (
  notification_id BIGINT NOT NULL REFERENCES order_notification(id) ON DELETE CASCADE,
  -- Zero is the guest viewer authorized by the notification's order cookie.
  viewer_id BIGINT NOT NULL,
  PRIMARY KEY (notification_id, viewer_id)
);

CREATE FUNCTION notify_order_status() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.id, 'ADMIN', 'ORDER_PLACED'), (NEW.id, 'OWNER', 'ORDER_PLACED');
  ELSIF NEW.status IS DISTINCT FROM OLD.status THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.id, 'OWNER', 'ORDER_' || NEW.status);
    IF NEW.status = 'CANCELLED' THEN
      INSERT INTO order_notification(order_id, audience, kind)
        VALUES (NEW.id, 'ADMIN', 'ORDER_CANCELLED');
      INSERT INTO order_notification(order_id, audience, shipper_id, kind)
        SELECT NEW.id, 'SHIPPER', shipper_id, 'ORDER_CANCELLED'
        FROM order_delivery WHERE order_id = NEW.id;
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER order_status_notification AFTER INSERT OR UPDATE OF status ON shop_order
  FOR EACH ROW EXECUTE FUNCTION notify_order_status();

CREATE FUNCTION notify_order_payment() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.status = 'REPORTED' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'ADMIN', 'PAYMENT_REPORTED');
  ELSIF NEW.status = 'PAID' AND NEW.method <> 'COD' THEN
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'PAYMENT_PAID');
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER order_payment_notification AFTER UPDATE OF status ON order_payment
  FOR EACH ROW WHEN (OLD.status IS DISTINCT FROM NEW.status) EXECUTE FUNCTION notify_order_payment();

CREATE FUNCTION notify_order_delivery() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' OR (NEW.status = 'ASSIGNED' AND (
      NEW.shipper_id IS DISTINCT FROM OLD.shipper_id OR OLD.status = 'FAILED')) THEN
    INSERT INTO order_notification(order_id, audience, shipper_id, kind)
      VALUES (NEW.order_id, 'SHIPPER', NEW.shipper_id, 'DELIVERY_ASSIGNED');
    INSERT INTO order_notification(order_id, audience, kind)
      VALUES (NEW.order_id, 'OWNER', 'DELIVERY_ASSIGNED');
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

CREATE TRIGGER order_delivery_notification AFTER INSERT OR UPDATE OF status, shipper_id ON order_delivery
  FOR EACH ROW EXECUTE FUNCTION notify_order_delivery();

CREATE FUNCTION notify_order_exchange() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_REQUESTED'),
             (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_REQUESTED');
    RETURN NEW;
  END IF;

  IF NEW.status IS DISTINCT FROM OLD.status THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_' || NEW.status);
    IF NEW.status IN ('CANCELLED', 'COMPLETED') THEN
      INSERT INTO order_notification(order_id, exchange_id, audience, kind)
        VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_' || NEW.status);
    END IF;
  END IF;

  IF NEW.return_shipper_id IS NOT NULL AND (NEW.return_shipper_id IS DISTINCT FROM OLD.return_shipper_id
      OR NEW.return_pickup_date IS DISTINCT FROM OLD.return_pickup_date) THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind)
      VALUES (NEW.order_id, NEW.id, 'SHIPPER', NEW.return_shipper_id, 'EXCHANGE_PICKUP_ASSIGNED');
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_PICKUP_ASSIGNED');
  END IF;

  IF NEW.return_picked_up_at IS NOT NULL AND OLD.return_picked_up_at IS NULL THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_PICKED_UP'),
             (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_PICKED_UP');
  END IF;
  IF NEW.return_inspected_at IS NOT NULL AND OLD.return_inspected_at IS NULL
      AND NEW.replacement_shipper_id IS NULL THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'ADMIN', 'EXCHANGE_REPLACEMENT_PENDING');
  END IF;

  IF NEW.replacement_shipper_id IS NOT NULL AND (
      NEW.replacement_shipper_id IS DISTINCT FROM OLD.replacement_shipper_id
      OR NEW.replacement_revised_eta IS DISTINCT FROM OLD.replacement_revised_eta) THEN
    INSERT INTO order_notification(order_id, exchange_id, audience, shipper_id, kind)
      VALUES (NEW.order_id, NEW.id, 'SHIPPER', NEW.replacement_shipper_id, 'EXCHANGE_REPLACEMENT_ASSIGNED');
    INSERT INTO order_notification(order_id, exchange_id, audience, kind)
      VALUES (NEW.order_id, NEW.id, 'OWNER', 'EXCHANGE_REPLACEMENT_ASSIGNED');
  END IF;
  RETURN NEW;
END;
$$;

CREATE TRIGGER order_exchange_notification AFTER INSERT OR UPDATE ON order_exchange
  FOR EACH ROW EXECUTE FUNCTION notify_order_exchange();
