-- Ask holders of already cancelled parcels to confirm the return to the warehouse.
INSERT INTO parcel_event(order_id,revision,actor,holder,action,note)
SELECT d.order_id,d.parcel_revision,coalesce(o.cancelled_by,d.assigned_by),d.shipper_id,'RETURN',
  'Đơn đã hủy. Vui lòng trả hàng về kho.'
FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
WHERE o.stock_return_pending AND d.custody='WITH_SHIPPER';

INSERT INTO order_notification(order_id,audience,shipper_id,kind)
SELECT d.order_id,'SHIPPER',d.shipper_id,'PARCEL_RETURN'
FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
WHERE o.stock_return_pending AND d.custody='WITH_SHIPPER';

UPDATE order_delivery d SET custody='RETURN_REQUESTED' FROM shop_order o
WHERE o.id=d.order_id AND o.stock_return_pending AND d.custody='WITH_SHIPPER';
