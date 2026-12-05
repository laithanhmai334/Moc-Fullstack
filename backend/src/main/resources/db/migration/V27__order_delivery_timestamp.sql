ALTER TABLE shop_order ADD COLUMN delivered_at TIMESTAMP WITH TIME ZONE;

UPDATE shop_order o
SET delivered_at=COALESCE(
  (SELECT d.completed_at FROM order_delivery d WHERE d.order_id=o.id),
  o.receive_deadline - INTERVAL '5 days',
  o.customer_received_at,
  o.created_at
)
WHERE o.status='DELIVERED';
