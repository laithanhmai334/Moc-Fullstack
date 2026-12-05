-- Rename V_NEXT to the next unused Flyway version, after SePay migration.
ALTER TABLE shop_order DROP CONSTRAINT IF EXISTS shop_order_status_check;
ALTER TABLE shop_order ADD CONSTRAINT ck_shop_order_status_v2 CHECK (status IN ('PENDING','CONFIRMED','SHIPPING','DELIVERED','CANCELLED'));
ALTER TABLE shop_order ADD COLUMN cancelled_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE shop_order ADD COLUMN refund_required BOOLEAN NOT NULL DEFAULT FALSE;
