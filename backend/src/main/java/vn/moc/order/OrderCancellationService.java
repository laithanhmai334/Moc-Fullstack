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
  // Fully paid SePay orders can be cancelled and refunded until a shipper first leaves with the parcel.
  if (Set.of("PENDING", "CONFIRMED").contains(order.status()) && "SEPAY".equals(order.payment().method())
      && "PAID".equals(order.payment().status()) && order.paymentReviewStatus() == null
      && !"PAYMENT".equals(order.disputeStatus()) && Boolean.TRUE.equals(db.queryForObject("""
          SELECT NOT EXISTS (SELECT 1 FROM order_delivery WHERE order_id=? AND status<>'ASSIGNED')
          AND NOT EXISTS (SELECT 1 FROM order_delivery_event WHERE order_id=? AND action='OUT_FOR_DELIVERY')
          """, Boolean.class, id, id))) {
   cancelLocked(order, "CUSTOMER_CANCELLED_PICKUP", null, null, false);
   refunds.enqueue(id);
   return owner == null ? orders.getGuest(id, tokenHash) : orders.get(id, owner);
  }
  if(!order.status().equals("PENDING"))throw ApiException.bad("Cửa hàng đã xác nhận, không thể tự hủy đơn. Vui lòng liên hệ cửa hàng");
  if ("PAYMENT".equals(order.disputeStatus())) throw ApiException.bad("Đơn đang chờ đối chiếu thanh toán");
  if(!Set.of("COD","SEPAY").contains(order.payment().method()))throw ApiException.bad("Đơn dùng phương thức thanh toán cũ, vui lòng liên hệ cửa hàng để hủy");
  if (!"UNPAID".equals(order.payment().status()) || Boolean.TRUE.equals(db.queryForObject("""
      SELECT EXISTS (SELECT 1 FROM sepay_va_order WHERE order_id=? AND paid_amount>0)
        OR EXISTS (SELECT 1 FROM sepay_va_webhook WHERE order_id=? AND processed_at IS NULL)
      """, Boolean.class, id, id)))
    throw ApiException.bad("Đơn đã ghi nhận giao dịch. Vui lòng liên hệ cửa hàng để được hỗ trợ");
  cancelLocked(order, null, null, null, false);
  return owner == null ? orders.getGuest(id, tokenHash) : orders.get(id, owner);
 }

 static final String EXPIRED_UNPAID = """
     o.status='PENDING' AND o.payment_expires_at<=CURRENT_TIMESTAMP
     AND EXISTS (SELECT 1 FROM order_payment p WHERE p.order_id=o.id AND p.method='SEPAY' AND p.status='UNPAID')
     AND NOT EXISTS (SELECT 1 FROM sepay_va_order v WHERE v.order_id=o.id AND v.paid_amount>0)
     AND NOT EXISTS (SELECT 1 FROM sepay_va_webhook w WHERE w.order_id=o.id AND w.processed_at IS NULL)
     AND NOT EXISTS (SELECT 1 FROM order_dispute q WHERE q.order_id=o.id AND q.kind='PAYMENT' AND q.state='OPEN')
     """;

 @Transactional
 public void expire(long id) {
  orders.lockOrder(id);
  if (Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM shop_order o WHERE o.id=? AND "
      + EXPIRED_UNPAID + ")", Boolean.class, id))) {
    cancelLocked(orders.get(id, null), "PAYMENT_EXPIRED", null, null, false);
  }
 }

 void rejectPaymentReport(long id, long admin, String note) {
  var order = orders.get(id, null);
  if (!"PENDING".equals(order.status()) || !"UNPAID".equals(order.payment().status())
      || order.paymentReviewStatus() != null) {
   throw ApiException.bad("Đơn có giao dịch cần xác minh hoặc đã được thanh toán");
  }
  cancelLocked(order, "PAYMENT_REPORT_REJECTED", admin, note, false);
 }

 @Transactional
 public void cancelUnreachableDelivery(long id, long admin) {
  orders.lockOrder(id);
  var order = orders.get(id, null);
  if ("CANCELLED".equals(order.status())) return;
  if (!"SHIPPING".equals(order.status()) || !Boolean.TRUE.equals(db.queryForObject("""
      SELECT EXISTS (SELECT 1 FROM order_delivery WHERE order_id=?
        AND status='FAILED' AND failure_kind IN ('CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED'))
      """, Boolean.class, id))) throw ApiException.bad("Đơn chưa được ghi nhận không liên hệ được khách");
  cancelLocked(order, "CUSTOMER_UNREACHABLE", admin, null, true);
  if ("SEPAY".equals(order.payment().method())) refunds.enqueue(id);
 }

 @Transactional
 public OrderView cancelByAdmin(long id, long admin, String note) {
  orders.lockOrder(id);
  var order = orders.get(id, null);
  if ("CANCELLED".equals(order.status())) return order;
  if (!Set.of("PENDING", "CONFIRMED", "SHIPPING").contains(order.status()))
   throw ApiException.bad("Chỉ có thể hủy đơn chưa giao thành công");
  boolean leftWarehouse = "SHIPPING".equals(order.status()) || Boolean.TRUE.equals(db.queryForObject("""
      SELECT EXISTS (SELECT 1 FROM order_delivery_event WHERE order_id=? AND action='OUT_FOR_DELIVERY')
      """, Boolean.class, id));
  cancelLocked(order, "STORE_CANCELLED", admin, note.trim(), leftWarehouse);
  if ("SEPAY".equals(order.payment().method())) refunds.enqueue(id);
  return orders.get(id, null);
 }

 @Transactional
 public OrderView receiveStockReturn(long id, long admin, boolean resellable, String note) {
  return receiveStockReturn(id,admin,resellable,note,null);
 }

 @Transactional
 public OrderView receiveStockReturn(long id, long admin, boolean resellable, String note,
     List<OrderCancellationController.Inspected> items) {
  orders.lockOrder(id);
  var order = orders.get(id, null);
  if ("RETURN_RECEIVED".equals(order.stockReturnStatus())) return order;
  if (!"RETURN_IN_TRANSIT".equals(order.stockReturnStatus()))
   throw ApiException.bad("Đơn không có kiện hàng đang chờ nhập lại kho");
  if (!resellable && (note == null || note.isBlank()))
   throw ApiException.bad("Vui lòng ghi lý do kiện hàng không thể nhập lại tồn bán");
  db.update("UPDATE order_delivery SET custody='AT_WAREHOUSE' WHERE order_id=?",id);
  var good=new TreeMap<Long,Integer>();
  if(items!=null) {
   for(var l:items) if(good.put(l.productId(),l.good())!=null) throw ApiException.bad("Trùng sản phẩm kiểm hàng");
   if(good.size()!=order.items().size()) throw ApiException.bad("Cần kiểm tra đủ từng dòng sản phẩm");
  }
  for(var l:order.items()) {
   int quantity=items==null ? (resellable ? l.quantity():0) : good.getOrDefault(l.productId(),-1);
   if(quantity<0 || quantity>l.quantity() || (resellable && quantity!=l.quantity()))
    throw ApiException.bad("Số lượng nhập lại không hợp lệ");
   good.put(l.productId(),quantity);
   db.update("UPDATE order_item SET returned_good=? WHERE order_id=? AND product_id=?",quantity,id,l.productId());
  }
  good.forEach((product,quantity)-> {
   if(quantity>0) vn.moc.admin.Inventory.restore(db,product,quantity,id,null);
  });
  db.update("""
      UPDATE shop_order SET stock_return_pending=FALSE,stock_returned_at=CURRENT_TIMESTAMP,
        stock_returned_by=?,stock_return_note=? WHERE id=?
      """, admin, note == null ? null : note.trim(), id);
  return orders.get(id, null);
 }

 private void cancelLocked(OrderView order, String reason, Long admin, String note, boolean waitForReturn) {
  long id = order.id();
  int changed=db.update("""
      UPDATE shop_order SET status='CANCELLED',cancelled_at=CURRENT_TIMESTAMP,
        cancellation_reason=?,cancelled_by=?,cancellation_note=?,stock_return_pending=?
      WHERE id=? AND status=?
      """,reason,admin,note,waitForReturn,id,order.status());
  if(changed!=1)throw ApiException.bad("Đơn vừa được cập nhật, vui lòng tải lại");
  if (Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM order_delivery WHERE order_id=? AND successor IS NOT NULL)",Boolean.class,id)))
   throw ApiException.bad("Cần xử lý bàn giao trước khi hủy đơn");
  if (admin != null) vn.moc.admin.StaffActivity.log(db,admin,"CANCEL",id,
      note != null ? note : "Khách từ chối hoặc không liên hệ được");
  if (waitForReturn) requestReturn(id, admin);
  else restoreStock(order);
  db.update("UPDATE moc_late_voucher SET redeemed_order_id=NULL WHERE redeemed_order_id=?", id);
 }

 // The holder confirms the physical return. Admin inspection still decides the stock.
 private void requestReturn(long id, long admin) {
  if (db.update("""
      INSERT INTO parcel_event(order_id,revision,actor,holder,action,note)
      SELECT order_id,parcel_revision,?,shipper_id,'RETURN','Đơn đã hủy. Vui lòng trả hàng về kho.'
      FROM order_delivery WHERE order_id=? AND custody='WITH_SHIPPER'
      """, admin, id) == 0) return;
  db.update("UPDATE order_delivery SET custody='RETURN_REQUESTED' WHERE order_id=?", id);
  db.update("""
      INSERT INTO order_notification(order_id,audience,shipper_id,kind)
      SELECT order_id,'SHIPPER',shipper_id,'PARCEL_RETURN' FROM order_delivery WHERE order_id=?
      """, id);
 }

 private void restoreStock(OrderView order) {
  var quantities=new TreeMap<Long,Integer>();
  for(var line:order.items())quantities.merge(line.productId(),line.quantity(),Math::addExact);
  // Lock product rows via ordered UPDATE, matching place() product lock ordering.
  for(var line:quantities.entrySet()){
   vn.moc.admin.Inventory.restore(db,line.getKey(),line.getValue(),order.id(),null);
  }
 }
}
