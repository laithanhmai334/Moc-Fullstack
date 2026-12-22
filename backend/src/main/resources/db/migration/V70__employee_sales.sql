CREATE VIEW employee_order_sales AS
SELECT a.actor_id, a.happened_at, o.status,
       CASE WHEN o.status='DELIVERED' AND p.status='PAID'
            THEN least(o.total,greatest(0,coalesce(v.paid_amount-v.refunded_amount,o.total)))
            ELSE 0 END AS revenue
FROM staff_activity a JOIN shop_order o ON o.id=a.target_id
LEFT JOIN order_payment p ON p.order_id=o.id
LEFT JOIN sepay_va_order v ON v.order_id=o.id AND v.paid_amount>0
WHERE a.action='CONFIRM';

CREATE INDEX staff_confirm_month ON staff_activity(actor_id,happened_at) WHERE action='CONFIRM';
