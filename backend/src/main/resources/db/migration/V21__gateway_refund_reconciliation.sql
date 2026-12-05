ALTER TABLE sepay_receipt ADD COLUMN refunded_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE sepay_receipt ADD COLUMN refund_reference VARCHAR(150) UNIQUE;
ALTER TABLE sepay_receipt ADD COLUMN refund_confirmed_by BIGINT REFERENCES app_user(id);
