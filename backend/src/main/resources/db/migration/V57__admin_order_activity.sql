-- Keep dispute details, photos and bank information out of the inbox.
CREATE FUNCTION notify_admin_dispute() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
  VALUES (NEW.order_id, 'ADMIN', CASE WHEN TG_OP = 'INSERT'
    THEN 'DISPUTE_' || NEW.kind ELSE 'REFUND_BANK_SUBMITTED' END);
  RETURN NEW;
END;
$$;

-- Delivery faults already generate delivery notifications.
CREATE TRIGGER customer_dispute_notification AFTER INSERT ON order_dispute
  FOR EACH ROW WHEN (NEW.kind <> 'DELIVERY_FAULT')
  EXECUTE FUNCTION notify_admin_dispute();

CREATE TRIGGER refund_bank_notification AFTER UPDATE OF state ON order_dispute
  FOR EACH ROW WHEN (OLD.state = 'BANK_DETAILS' AND NEW.state = 'MANUAL_REFUND')
  EXECUTE FUNCTION notify_admin_dispute();

-- Recover unresolved customer reports once, without re-opening closed cases.
INSERT INTO order_notification(order_id, audience, kind, created_at)
SELECT order_id, 'ADMIN',
       CASE WHEN state = 'MANUAL_REFUND' THEN 'REFUND_BANK_SUBMITTED' ELSE 'DISPUTE_' || kind END,
       created_at
FROM order_dispute
WHERE kind <> 'DELIVERY_FAULT' AND state IN ('OPEN', 'MANUAL_REFUND')
ORDER BY id;

CREATE FUNCTION notify_admin_order_activity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
  VALUES (NEW.order_id, 'ADMIN', TG_ARGV[0]);
  RETURN NEW;
END;
$$;

-- V46 covers the other delivery failure reasons.
CREATE TRIGGER unreachable_delivery_notification AFTER UPDATE OF status ON order_delivery
  FOR EACH ROW WHEN (NEW.status = 'FAILED' AND OLD.status <> 'FAILED'
    AND NEW.failure_kind = 'CUSTOMER_UNREACHABLE')
  EXECUTE FUNCTION notify_admin_order_activity('DELIVERY_UNREACHABLE');

CREATE TRIGGER sepay_checkout_notification AFTER INSERT ON sepay_attempt
  FOR EACH ROW EXECUTE FUNCTION notify_admin_order_activity('PAYMENT_STARTED');

CREATE FUNCTION notify_admin_late_voucher() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, audience, kind)
  VALUES (NEW.source_order_id, 'ADMIN', 'LATE_VOUCHER_CLAIMED');
  RETURN NEW;
END;
$$;

CREATE TRIGGER late_voucher_notification AFTER INSERT ON moc_late_voucher
  FOR EACH ROW EXECUTE FUNCTION notify_admin_late_voucher();

CREATE FUNCTION notify_admin_exchange_handoff() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(order_id, exchange_id, audience, kind)
  VALUES (NEW.order_id, NEW.id, 'ADMIN', TG_ARGV[0]);
  RETURN NEW;
END;
$$;

CREATE TRIGGER exchange_pickup_failure_notification AFTER UPDATE OF pickup_failure_note ON order_exchange
  FOR EACH ROW WHEN (OLD.pickup_failure_note IS NULL AND NEW.pickup_failure_note IS NOT NULL)
  EXECUTE FUNCTION notify_admin_exchange_handoff('EXCHANGE_PICKUP_FAILED');

CREATE TRIGGER exchange_delivery_failure_notification AFTER UPDATE OF replacement_failure_note ON order_exchange
  FOR EACH ROW WHEN (OLD.replacement_failure_note IS NULL AND NEW.replacement_failure_note IS NOT NULL)
  EXECUTE FUNCTION notify_admin_exchange_handoff('EXCHANGE_REPLACEMENT_FAILED');

