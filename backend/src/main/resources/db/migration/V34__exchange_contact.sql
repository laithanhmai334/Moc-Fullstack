ALTER TABLE order_exchange
  ADD COLUMN contact_recipient VARCHAR(100),
  ADD COLUMN contact_phone VARCHAR(20),
  ADD COLUMN contact_address VARCHAR(500),
  ADD CHECK (num_nonnulls(contact_recipient, contact_phone, contact_address) IN (0, 3));
