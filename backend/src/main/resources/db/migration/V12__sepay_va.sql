-- Run AFTER the existing SePay and order-cancellation migrations. Rename V_NEXT to next unused Flyway version.
CREATE TABLE sepay_va_order (
 order_id BIGINT PRIMARY KEY REFERENCES shop_order(id), bank_id VARCHAR(36) NOT NULL,
 code VARCHAR(15) NOT NULL UNIQUE, amount BIGINT NOT NULL CHECK(amount>0),
 remote_id VARCHAR(36) UNIQUE, va_number VARCHAR(50),bank_name VARCHAR(100),qr_url VARCHAR(2000),account_name VARCHAR(200),
 create_attempted BOOLEAN NOT NULL DEFAULT FALSE,
 paid_amount BIGINT NOT NULL DEFAULT 0,refunded_amount BIGINT NOT NULL DEFAULT 0,
 next_check TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,lease_token VARCHAR(36),last_error VARCHAR(200),
 CHECK(paid_amount>=0 AND paid_amount<=amount),CHECK(refunded_amount>=0 AND refunded_amount<=paid_amount)
);
CREATE TABLE sepay_va_receipt (
 transaction_id VARCHAR(36) PRIMARY KEY,order_id BIGINT NOT NULL REFERENCES sepay_va_order(order_id),amount BIGINT NOT NULL CHECK(amount>0)
);
CREATE TABLE sepay_va_refund (
 transaction_id VARCHAR(36) PRIMARY KEY REFERENCES sepay_va_receipt(transaction_id),order_id BIGINT NOT NULL REFERENCES sepay_va_order(order_id),
 amount BIGINT NOT NULL CHECK(amount>0),idempotency_key VARCHAR(100) NOT NULL UNIQUE,refund_id VARCHAR(100) UNIQUE,
 status VARCHAR(20) NOT NULL CHECK(status IN ('NEW','pending','succeeded','failed','rejected','REVIEW'))
);
CREATE INDEX ix_sepay_va_check ON sepay_va_order(next_check);
