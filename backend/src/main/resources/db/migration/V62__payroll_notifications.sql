ALTER TABLE order_notification
  ALTER COLUMN order_id DROP NOT NULL,
  ADD COLUMN payroll_period date,
  DROP CONSTRAINT order_notification_category_check,
  ADD CHECK (category IN ('ORDER', 'REVIEW', 'PAYROLL')),
  ADD CHECK (
    (category = 'PAYROLL' AND kind = 'PAYROLL_PAID' AND audience = 'PERSONAL'
      AND payroll_period IS NOT NULL AND order_id IS NULL AND exchange_id IS NULL)
    OR (category <> 'PAYROLL' AND kind <> 'PAYROLL_PAID'
      AND payroll_period IS NULL AND order_id IS NOT NULL)
  ),
  ADD FOREIGN KEY (recipient_id, payroll_period)
    REFERENCES shipper_payroll(shipper_id, period_start) ON DELETE CASCADE;

CREATE UNIQUE INDEX payroll_paid_once ON order_notification(recipient_id, payroll_period)
  WHERE category = 'PAYROLL';

CREATE FUNCTION notify_payroll_paid() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO order_notification(audience, recipient_id, category, kind, payroll_period)
  VALUES ('PERSONAL', NEW.shipper_id, 'PAYROLL', 'PAYROLL_PAID', NEW.period_start);
  RETURN NEW;
END;
$$;

CREATE TRIGGER payroll_paid AFTER UPDATE OF paid_at ON shipper_payroll
  FOR EACH ROW WHEN (OLD.paid_at IS NULL AND NEW.paid_at IS NOT NULL)
  EXECUTE FUNCTION notify_payroll_paid();
