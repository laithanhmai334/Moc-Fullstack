package vn.moc.order;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;
@Service
public class SepayService {
 private final JdbcTemplate db;private final OrderRepository orders;private final SepayConfig config;private final ObjectMapper mapper;
 public SepayService(JdbcTemplate db,OrderRepository orders,SepayConfig config,ObjectMapper mapper){this.db=db;this.orders=orders;this.config=config;this.mapper=mapper;}
 @org.springframework.beans.factory.annotation.Autowired(required=false) private SepayVaStore vaStore;
 public record Field(String name,String value){}
 public record Checkout(String action,String invoice,List<Field> fields){}
 public record Attempt(String invoice,long orderId,long amount,String fields,boolean review){}
 public record Status(OrderView order,boolean reviewRequired){}
 private Attempt find(String ref){return db.query("SELECT * FROM sepay_attempt WHERE invoice=?",(r,n)->new Attempt(r.getString("invoice"),r.getLong("order_id"),r.getLong("amount"),r.getString("fields_json"),r.getBoolean("requires_review")),ref).stream().findFirst().orElseThrow(ApiException::missing);}
 @Transactional
 public Checkout create(long id,long owner){
  return create(id, owner, null);
 }
 @Transactional
 public Checkout createGuest(long id, String tokenHash) {
  return create(id, null, tokenHash);
 }
 private Checkout create(long id, Long owner, String tokenHash) {
  if(!config.enabled())throw ApiException.bad("SePay Sandbox chưa được bật");
  orders.lockOrder(id);
  var o = owner == null ? orders.getGuest(id, tokenHash) : orders.get(id, owner);
  if(vaStore!=null&&db.queryForObject("SELECT COUNT(*) FROM sepay_va_order WHERE order_id=?",Integer.class,id)>0)throw ApiException.bad("Đơn sử dụng VA; xem thông tin chuyển khoản trong đơn hàng");
  if(!o.payment().method().equals("SEPAY")||o.payment().status().equals("PAID")||!o.status().equals("PENDING"))throw ApiException.bad("Đơn không chờ thanh toán SePay");
  var existing=db.query("SELECT invoice FROM sepay_attempt WHERE order_id=?",(r,n)->r.getString(1),id);
  if(!existing.isEmpty()){
   var a=find(existing.get(0));if(a.review())throw ApiException.bad("Giao dịch cần đối soát, vui lòng liên hệ cửa hàng trước khi thanh toán tiếp");
   try{return new Checkout("https://pay-sandbox.sepay.vn/v1/checkout/init",a.invoice(),Arrays.asList(mapper.readValue(a.fields(),Field[].class)));}
   catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
  }
  String ref="MOC"+UUID.randomUUID().toString().replace("-","");
  var f=new LinkedHashMap<String,String>();f.put("order_amount",Long.toString(o.total()));f.put("merchant",config.merchant());f.put("currency","VND");f.put("operation","PURCHASE");f.put("order_description","Thanh toan don hang MOC "+id);f.put("order_invoice_number",ref);f.put("payment_method","BANK_TRANSFER");
  for(String flow:List.of("success","error","cancel"))f.put(flow+"_url",config.returnUrl()+"?invoice="+ref+"&flow="+flow
      +(owner == null ? "&guestOrder="+id : ""));
  f.put("signature",SepaySigner.sign(config.secret(),f));
  var fields=f.entrySet().stream().map(e->new Field(e.getKey(),e.getValue())).toList();String json;
  try{json=mapper.writeValueAsString(fields);}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
  db.update("INSERT INTO sepay_attempt(invoice,order_id,amount,fields_json) VALUES(?,?,?,?)",ref,id,o.total(),json);
  return new Checkout("https://pay-sandbox.sepay.vn/v1/checkout/init",ref,fields);
 }
 public Status status(String ref,long owner){var a=find(ref);return new Status(orders.get(a.orderId(),owner),a.review());}
 public Status guestStatus(long id, String ref, String tokenHash) {
  var order = orders.getGuest(id, tokenHash);
  var attempt = find(ref);
  if (attempt.orderId() != id) throw ApiException.missing();
  return new Status(order, attempt.review());
 }
 public void assertNoReview(long id) {
  if (vaStore != null && db.queryForObject("""
      SELECT COUNT(*) FROM sepay_va_order v JOIN order_payment p USING(order_id)
      WHERE v.order_id=? AND (v.last_error IS NOT NULL OR
        (v.paid_amount-v.refunded_amount<>v.amount AND NOT
          (v.paid_amount=0 AND v.refunded_amount=0 AND p.status='PAID'
           AND p.method='SEPAY' AND p.confirmed_by IS NOT NULL)))
      """,Integer.class,id)>0) throw ApiException.bad("VA cần đối soát trước khi xử lý đơn");
  if(db.queryForObject("SELECT COUNT(*) FROM sepay_attempt WHERE order_id=? AND requires_review=TRUE",Integer.class,id)>0)
    throw ApiException.bad("Giao dịch SePay cần đối soát trước khi giao hàng");
 }
 private static String text(JsonNode object,String key){var n=object.get(key);if(n==null||!n.isTextual()||n.asText().isBlank()||n.asText().length()>200)throw ApiException.bad("Dữ liệu IPN SePay không hợp lệ");return n.asText();}
 private static long amount(JsonNode object,String key){var n=object.get(key);if(n==null||(!n.isTextual()&&!n.isNumber()))throw ApiException.bad("Thiếu số tiền IPN");String s=n.asText();if(!s.matches("[0-9]{1,18}(\\.[0-9]{1,2})?"))throw ApiException.bad("Số tiền IPN không hợp lệ");try{return new BigDecimal(s).longValueExact();}catch(ArithmeticException e){throw ApiException.bad("Số tiền IPN không nguyên");}}
 @Transactional
 public void ipn(JsonNode body){
  String event=text(body,"notification_type");
  if(!Set.of("ORDER_PAID","TRANSACTION_VOID").contains(event))return;
  var order=body.path("order");String invoice=text(order,"order_invoice_number");if(!invoice.matches("MOC[a-f0-9]{32}"))throw ApiException.missing();
  var a=find(invoice);orders.lockOrder(a.orderId());a=find(invoice);var o=orders.get(a.orderId(),null);
  if(!o.payment().method().equals("SEPAY"))throw ApiException.bad("Đơn không thanh toán SePay");
  if(event.equals("TRANSACTION_VOID")){
   db.update("UPDATE sepay_attempt SET requires_review=TRUE WHERE invoice=?",invoice);return;
  }
  var tx=body.path("transaction");
  if(!text(order,"order_status").equals("CAPTURED")||!text(tx,"transaction_status").equals("APPROVED")||!text(tx,"transaction_type").equals("PAYMENT")||!text(tx,"payment_method").equals("BANK_TRANSFER"))throw ApiException.bad("IPN chưa phải thanh toán thành công");
  if(!text(order,"order_currency").equals("VND")||!text(tx,"transaction_currency").equals("VND")||amount(order,"order_amount")!=a.amount()||amount(tx,"transaction_amount")!=a.amount()||o.total()!=a.amount())throw ApiException.bad("IPN sai số tiền hoặc tiền tệ");
  String transaction=text(tx,"id"),gatewayId=text(tx,"transaction_id");
  if(!transaction.matches("[A-Za-z0-9_-]{1,100}")||!gatewayId.matches("[A-Za-z0-9_-]{1,94}"))throw ApiException.bad("Mã giao dịch không hợp lệ");
  int inserted=db.update("INSERT INTO sepay_receipt(transaction_id,gateway_transaction_id,invoice,amount) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",transaction,gatewayId,invoice,a.amount());
  if(inserted!=1){
   int same=db.queryForObject("SELECT COUNT(*) FROM sepay_receipt WHERE transaction_id=? AND gateway_transaction_id=? AND invoice=? AND amount=?",Integer.class,transaction,gatewayId,invoice,a.amount());
   if(same==1)return;throw ApiException.bad("Mã giao dịch đã được dùng cho đơn khác");
  }
  if(o.payment().status().equals("PAID")){
   db.update("UPDATE sepay_attempt SET requires_review=TRUE WHERE invoice=?",invoice);return;
  }
  db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP,transaction_ref=? WHERE order_id=? AND status<>'PAID'","SEPAY:"+gatewayId,a.orderId());
  db.update("UPDATE sepay_attempt SET paid_at=CURRENT_TIMESTAMP WHERE invoice=?",invoice);
 }
}
