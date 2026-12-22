ALTER TABLE order_dispute ADD COLUMN incident TEXT;
-- The original failure and its automatic report share the transaction timestamp.
UPDATE order_dispute q SET incident='delivery-' || e.id
FROM order_delivery_event e
WHERE q.kind='DELIVERY_FAULT' AND q.order_id=e.order_id AND
  (q.delivery_key='employee-fault-' || e.id OR
   (q.fault_role IN ('SHIPPER','CUSTOMER') AND q.created_at=e.created_at AND
    e.action IN ('FAILED','SHIPPER_UNABLE','SHIPPER_ACCIDENT','CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED')
    AND e.actor_id IS NOT NULL AND (q.fault_role='CUSTOMER' OR e.actor_id=q.subject_id)));
UPDATE order_dispute q SET state='REJECTED',decision_note='Tai nạn không tính lỗi'
FROM order_delivery_event e WHERE q.incident='delivery-' || e.id AND e.action='SHIPPER_ACCIDENT'
  AND q.state='OPEN' AND q.fault_role='SHIPPER';

ALTER TABLE order_fault
  ADD COLUMN incident TEXT,
  ADD COLUMN severity TEXT NOT NULL DEFAULT 'MINOR' CHECK (severity IN ('MINOR','MAJOR','CRITICAL')),
  ADD COLUMN appeal_note VARCHAR(500),
  ADD COLUMN appealed_at TIMESTAMPTZ,
  ADD COLUMN appeal_result VARCHAR(500),
  ADD COLUMN reviewed_by BIGINT REFERENCES app_user(id),
  ADD COLUMN reviewed_at TIMESTAMPTZ,
  ADD COLUMN revoked_at TIMESTAMPTZ,
  ADD COLUMN revoked_by BIGINT REFERENCES app_user(id),
  ADD COLUMN revoke_note VARCHAR(500);
-- Keep historical decisions intact, including any already duplicated records.
UPDATE order_fault f SET incident=q.incident FROM order_dispute q WHERE f.dispute_id=q.id
  AND q.id=(SELECT min(s.id) FROM order_dispute s JOIN order_fault t ON t.dispute_id=s.id WHERE s.incident=q.incident);
UPDATE order_dispute q SET state='REJECTED',decision_note='Đã xác định người chịu trách nhiệm cho lần giao này'
WHERE q.state='OPEN' AND EXISTS (SELECT 1 FROM order_fault f WHERE f.incident=q.incident);
CREATE UNIQUE INDEX one_active_fault_per_incident ON order_fault(incident) WHERE revoked_at IS NULL;
CREATE INDEX fault_history ON order_fault(user_id,created_at DESC) WHERE revoked_at IS NULL;
CREATE INDEX pending_fault_reviews ON order_dispute(order_id,incident) WHERE state='OPEN';
CREATE INDEX fault_incident ON order_dispute(incident) WHERE incident IS NOT NULL;

ALTER TABLE order_notification DROP CONSTRAINT order_notification_audience_check,
  ADD COLUMN recipient_id BIGINT REFERENCES app_user(id),
  ADD CONSTRAINT order_notification_audience_check CHECK (audience IN ('ADMIN','OWNER','SHIPPER','PERSONAL')),
  ADD CHECK ((audience='PERSONAL')=(recipient_id IS NOT NULL));
CREATE INDEX fault_notifications ON order_notification(recipient_id,id DESC) WHERE recipient_id IS NOT NULL;

ALTER TABLE shipper_payroll
  ADD COLUMN quality_budget BIGINT NOT NULL DEFAULT 0 CHECK (quality_budget BETWEEN 0 AND 1000000000),
  ADD COLUMN paid_penalty_percent INTEGER CHECK (paid_penalty_percent BETWEEN 0 AND 100),
  ADD COLUMN paid_fault_count BIGINT CHECK (paid_fault_count>=0);
UPDATE shipper_payroll SET paid_penalty_percent=0, paid_fault_count=0 WHERE paid_at IS NOT NULL;
