-- Keep the original key so paid shipper records and legacy clients remain valid.
ALTER TABLE shipper_payroll
  ADD COLUMN staff_role text NOT NULL DEFAULT 'SHIPPER' CHECK (staff_role IN ('SHIPPER','EMPLOYEE')),
  ADD COLUMN terms jsonb,
  ADD COLUMN settlement jsonb,
  ADD COLUMN proof bytea,
  ADD COLUMN received_at timestamptz,
  ADD COLUMN discussions jsonb NOT NULL DEFAULT '[]',
  ADD CHECK (paid_at IS NOT NULL OR (proof IS NULL AND received_at IS NULL AND settlement IS NULL)),
  ADD CHECK (proof IS NULL OR octet_length(proof) BETWEEN 1 AND 5242880);

CREATE INDEX payroll_pickups ON order_exchange(return_shipper_id,return_picked_up_at)
  WHERE return_picked_up_at IS NOT NULL;
CREATE INDEX payroll_replacements ON order_exchange(replacement_shipper_id,completed_at)
  WHERE status='COMPLETED';
