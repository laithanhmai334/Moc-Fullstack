ALTER TABLE shop_order ADD COLUMN payment_expires_at TIMESTAMP WITH TIME ZONE;

UPDATE shop_order o SET payment_expires_at = CURRENT_TIMESTAMP + INTERVAL '24 hours'
WHERE o.status = 'PENDING' AND EXISTS (
  SELECT 1 FROM order_payment p WHERE p.order_id = o.id AND p.method = 'SEPAY' AND p.status = 'UNPAID'
);

CREATE INDEX idx_order_payment_expiry ON shop_order (payment_expires_at, id)
  WHERE status = 'PENDING' AND payment_expires_at IS NOT NULL;
CREATE INDEX idx_orders_user_id_desc ON shop_order (user_id, id DESC);
CREATE INDEX idx_order_item_order_id ON order_item (order_id, id);
CREATE INDEX idx_catalog_active_category_id ON product (category_id, id) WHERE active;
CREATE INDEX idx_catalog_active_price ON product (price, id) WHERE active;
CREATE INDEX idx_sepay_attempt_review ON sepay_attempt (order_id) WHERE requires_review;
