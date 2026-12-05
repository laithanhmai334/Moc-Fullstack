ALTER TABLE order_return
  ADD COLUMN refund_bank_name VARCHAR(100),
  ADD COLUMN refund_account_number VARCHAR(34),
  ADD COLUMN refund_account_holder VARCHAR(150);

ALTER TABLE order_return ADD CONSTRAINT ck_return_refund_account_complete CHECK (
  (refund_bank_name IS NULL AND refund_account_number IS NULL AND refund_account_holder IS NULL)
  OR
  (refund_bank_name IS NOT NULL AND refund_account_number IS NOT NULL AND refund_account_holder IS NOT NULL)
);
