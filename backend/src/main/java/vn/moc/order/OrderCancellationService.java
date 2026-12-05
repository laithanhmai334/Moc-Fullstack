package vn.moc.order;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;
@Service
public class OrderCancellationService {
 private final JdbcTemplate db;private final OrderRepository orders;
 private final SepayVaRefunds refunds;
 public OrderCancellationService(JdbcTemplate db,OrderRepository orders,SepayVaRefunds refunds){
  this.db=db;this.orders=orders;this.refunds=refunds;
 }
 @Transactional
 public OrderView cancel(long id,long owner){
  return cancel(id, owner, null);
 }

 @Transactional
 public OrderView cancelGuest(long id, String tokenHash) {
  return cancel(id, null, tokenHash);
 }

 private OrderView cancel(long id, Long owner, String tokenHash) {
  // Same order lock as admin advance and SePay IPN: one of the racing actions wins.
  orders.lockOrder(id);
  var order=owner == null ? orders.getGuest(id, tokenHash) : orders.get(id, owner);
  if(order.status().equals("CANCELLED"))return order;
  if(!order.status().equals("PENDING"))throw ApiException.bad("Cửa hàng đã xác nhận, không thể tự hủy đơn. Vui lòng liên hệ cửa hàng");
  if(!Set.of("COD","SEPAY").contains(order.payment().method()))throw ApiException.bad("Đơn dùng phương thức thanh toán cũ, vui lòng liên hệ cửa hàng để hủy");
  if (!"UNPAID".equals(order.payment().status()) || Boolean.TRUE.equals(db.queryForObject("""
      SELECT EXISTS (SELECT 1 FROM sepay_va_order WHERE order_id=? AND paid_amount>0)
        OR EXISTS (SELECT 1 FROM sepay_va_webhook WHERE order_id=? AND processed_at IS NULL)
      """, Boolean.class, id, id)))
    throw ApiException.bad("Đơn đã ghi nhận giao dịch. Vui lòng liên hệ cửa hàng để được hỗ trợ");
  cancelLocked(order);
  return owner == null ? orders.getGuest(id, tokenHash) : orders.get(id, owner);
 }

 static final String EXPIRED_UNPAID = """
     o.status='PENDING' AND o.payment_expires_at<=CURRENT_TIMESTAMP
     AND EXISTS (SELECT 1 FROM order_payment p WHERE p.order_id=o.id AND p.method='SEPAY' AND p.status='UNPAID')
     AND NOT EXISTS (SELECT 1 FROM sepay_va_order v WHERE v.order_id=o.id AND v.paid_amount>0)
     AND NOT EXISTS (SELECT 1 FROM sepay_va_webhook w WHERE w.order_id=o.id AND w.processed_at IS NULL)
     """;

 @Transactional
 public void expire(long id) {
  orders.lockOrder(id);
  if (Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM shop_order o WHERE o.id=? AND "
      + EXPIRED_UNPAID + ")", Boolean.class, id))) {
    cancelLocked(orders.get(id, null));
  }
 }

 @Transactional
 public void cancelUnreachableDelivery(long id) {
  orders.lockOrder(id);
  var order = orders.get(id, null);
  if ("CANCELLED".equals(order.status())) return;
  if (!"SHIPPING".equals(order.status()) || !Boolean.TRUE.equals(db.queryForObject("""
      SELECT EXISTS (SELECT 1 FROM order_delivery WHERE order_id=?
        AND status='FAILED' AND failure_kind='CUSTOMER_UNREACHABLE')
      """, Boolean.class, id))) throw ApiException.bad("Đơn chưa được ghi nhận không liên hệ được khách");
  cancelLocked(order);
  if ("SEPAY".equals(order.payment().method()) && "PAID".equals(order.payment().status())) {
   refunds.enqueue(id);
  }
 }

 private void cancelLocked(OrderView order) {
  long id = order.id();
  int changed=db.update("UPDATE shop_order SET status='CANCELLED',cancelled_at=CURRENT_TIMESTAMP WHERE id=? AND status=?",id,order.status());
  if(changed!=1)throw ApiException.bad("Đơn vừa được cập nhật, vui lòng tải lại");
  var quantities=new TreeMap<Long,Integer>();
  for(var line:order.items())quantities.merge(line.productId(),line.quantity(),Math::addExact);
  // Lock product rows via ordered UPDATE, matching place() product lock ordering.
  for(var line:quantities.entrySet()){
   int restored=db.update("UPDATE product SET stock=stock+? WHERE id=?",line.getValue(),line.getKey());
   if(restored!=1)throw ApiException.bad("Không thể hoàn lại tồn kho, giao dịch hủy đã được hoàn tác");
  }
  db.update("UPDATE moc_late_voucher SET redeemed_order_id=NULL WHERE redeemed_order_id=?", id);
 }
}
