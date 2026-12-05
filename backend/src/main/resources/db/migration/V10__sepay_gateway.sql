-- AFTER bank transfer module, whether MoMo/VNPay were installed or not.
ALTER TABLE order_payment DROP CONSTRAINT IF EXISTS order_payment_method_check;
ALTER TABLE order_payment DROP CONSTRAINT IF EXISTS ck_order_payment_method_v2;
ALTER TABLE order_payment DROP CONSTRAINT IF EXISTS ck_order_payment_method_v3;
ALTER TABLE order_payment ADD CONSTRAINT ck_order_payment_method_v4 CHECK (method IN ('COD','BANK_TRANSFER','VNPAY','MOMO','SEPAY'));
CREATE TABLE sepay_attempt (
 invoice VARCHAR(35) PRIMARY KEY,
 order_id BIGINT NOT NULL UNIQUE REFERENCES shop_order(id),
 amount BIGINT NOT NULL CHECK(amount>0),
 fields_json TEXT NOT NULL,
 requires_review BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
 paid_at TIMESTAMP WITH TIME ZONE
);
CREATE TABLE sepay_receipt (
 transaction_id VARCHAR(100) PRIMARY KEY,
 gateway_transaction_id VARCHAR(100) NOT NULL UNIQUE,
 invoice VARCHAR(35) NOT NULL REFERENCES sepay_attempt(invoice),
 amount BIGINT NOT NULL CHECK(amount>0),
 received_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
