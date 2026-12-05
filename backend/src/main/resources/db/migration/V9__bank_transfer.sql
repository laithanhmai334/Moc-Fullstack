-- Rename V_NEXT to the next unused Flyway version. Run once through Flyway.
CREATE TABLE order_payment (
 order_id BIGINT PRIMARY KEY REFERENCES shop_order(id),
 method VARCHAR(20) NOT NULL CHECK (method IN ('COD','BANK_TRANSFER')),
 status VARCHAR(20) NOT NULL CHECK (status IN ('UNPAID','REPORTED','PAID')),
 bank_name VARCHAR(200), account_number VARCHAR(100), account_name VARCHAR(200),
 transfer_content VARCHAR(100), reported_at TIMESTAMP WITH TIME ZONE,
 paid_at TIMESTAMP WITH TIME ZONE,
 confirmed_by BIGINT REFERENCES app_user(id),
 transaction_ref VARCHAR(100) UNIQUE
);
-- Existing orders are COD. Delivered COD is treated as collected, matching delivery semantics.
INSERT INTO order_payment(order_id,method,status,paid_at)
SELECT id,'COD',CASE WHEN status='DELIVERED' THEN 'PAID' ELSE 'UNPAID' END,
 CASE WHEN status='DELIVERED' THEN created_at ELSE NULL END
FROM shop_order;
