ALTER TABLE shop_order ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE shop_order ADD COLUMN guest_token_hash VARCHAR(64);
ALTER TABLE shop_order ADD CONSTRAINT shop_order_has_owner
  CHECK (user_id IS NOT NULL OR guest_token_hash IS NOT NULL);
ALTER TABLE shop_order DROP CONSTRAINT shop_order_user_id_request_key_key;
CREATE UNIQUE INDEX shop_order_account_request
  ON shop_order(user_id,request_key) WHERE guest_token_hash IS NULL;
CREATE UNIQUE INDEX shop_order_guest_request
  ON shop_order(guest_token_hash,request_key) WHERE guest_token_hash IS NOT NULL;

CREATE TABLE checkout_shipping (
  user_id BIGINT PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
  recipient VARCHAR(100) NOT NULL,
  phone VARCHAR(20) NOT NULL,
  address VARCHAR(500) NOT NULL,
  delivery_zone VARCHAR(5) NOT NULL CHECK (delivery_zone IN ('HCM','OTHER'))
);
