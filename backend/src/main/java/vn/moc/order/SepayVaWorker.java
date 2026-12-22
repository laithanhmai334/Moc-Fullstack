package vn.moc.order;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Configuration
@EnableScheduling
class SepayVaScheduling {}

@Component
public class SepayVaWorker {
 private static final String WORK = """
     ((v.remote_id IS NULL AND EXISTS(SELECT 1 FROM shop_order o
         WHERE o.id=v.order_id AND o.status<>'CANCELLED'))
       OR v.manual_check_pending OR EXISTS(SELECT 1 FROM sepay_va_webhook w
         WHERE w.order_id=v.order_id AND w.processed_at IS NULL AND w.attempts<10))
     """;
 private final SepayVaConfig cfg;
 private final SepayVaApi api;
 private final SepayVaStore store;

 public SepayVaWorker(SepayVaConfig cfg, SepayVaApi api, SepayVaStore store) {
  this.cfg = cfg;
  this.api = api;
  this.store = store;
 }

 @Scheduled(fixedDelayString="${moc.sepay-va.job-delay-ms:3000}",
     initialDelayString="${moc.sepay-va.initial-delay-ms:0}")
 public void tick() {
  if (!cfg.enabled) return;
  var ids = store.db.queryForList("SELECT v.order_id FROM sepay_va_order v WHERE v.next_check<=CURRENT_TIMESTAMP AND "
      + WORK + " ORDER BY v.next_check,v.order_id LIMIT 20", Long.class);
  for (long id : ids) {
   try {
    runOne(id);
   } catch (RuntimeException failure) {
    org.slf4j.LoggerFactory.getLogger(SepayVaWorker.class)
        .warn("SePay job interrupted for order {} ({})", id, failure.getClass().getSimpleName());
   }
  }
 }

 private void runOne(long id) {
   String lease = UUID.randomUUID().toString();
   if (store.db.update("""
       UPDATE sepay_va_order v SET lease_token=?,next_check=CURRENT_TIMESTAMP+INTERVAL '5 minutes'
       WHERE v.order_id=? AND v.next_check<=CURRENT_TIMESTAMP AND
       """ + WORK, lease, id) == 0) return;
   String errorMessage = null;
   try {
    process(id);
   } catch (RuntimeException error) {
    errorMessage = error instanceof SepayVaApi.Failure failure ? "SePay HTTP " + failure.status
        : "Chưa xác minh được giao dịch SePay";
   }
   // Commit retry state and lease release together. An interrupted update leaves an expiring lease.
   boolean failed = errorMessage != null;
   store.db.update("""
       UPDATE sepay_va_order SET lease_token=NULL,
         last_error=COALESCE(?,last_error),
         manual_check_pending=manual_check_pending AND ? AND manual_failures<4,
         manual_failures=CASE WHEN manual_check_pending AND ? THEN manual_failures+1 ELSE 0 END,
         next_check=CURRENT_TIMESTAMP + CASE
           WHEN NOT ? THEN INTERVAL '3 seconds'
           WHEN manual_check_pending THEN INTERVAL '30 seconds' * power(2,LEAST(manual_failures,4))
           ELSE INTERVAL '30 seconds' END
       WHERE order_id=? AND lease_token=?
       """, errorMessage, failed, failed, failed, id, lease);
 }

 private void process(long id) {
  var events = store.db.query("""
      SELECT transaction_id,amount,reference,transaction_date FROM sepay_va_webhook
      WHERE order_id=? AND processed_at IS NULL AND attempts<10
      ORDER BY transaction_id
      """, (rs, n) -> new Event(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4)), id);
  try {
   processEvents(id, events);
  } catch (RuntimeException failure) {
   // A process crash before verification must not consume the last attempt.
   for (var event : events) store.db.update("""
       UPDATE sepay_va_webhook SET attempts=attempts+1
       WHERE transaction_id=? AND processed_at IS NULL AND attempts<10
       """, event.id());
   throw failure;
  }
 }

 private void processEvents(long id, List<Event> events) {
  var row = store.row(id);
  if (row.get("remote_id") == null) {
   provision(id, row);
   row = store.row(id);
  }
  if (row.get("remote_id") == null) {
   if (!events.isEmpty()) throw new IllegalStateException("Awaiting VA identity");
   return;
  }
  boolean manualCheck = Boolean.TRUE.equals(row.get("manual_check_pending"));
  boolean allVerified = (events.isEmpty() && !manualCheck) || reconcile(id, row, events);
  if (!allVerified) throw new IllegalStateException("Awaiting matching webhook receipt");
  if (store.db.queryForObject("""
      SELECT COUNT(*) FROM sepay_va_webhook WHERE order_id=? AND processed_at IS NULL AND attempts>=10
      """, Integer.class, id) == 0) {
   store.db.update("UPDATE sepay_va_order SET last_error=NULL WHERE order_id=? AND paid_amount<=amount", id);
  }
 }

 private record Event(long id, long amount, String reference, String transactionDate) {
  boolean matches(JsonNode transaction, long value) {
   return value == amount && (!reference.isEmpty()
       ? reference.equals(transaction.path("reference_number").asText())
       : !transactionDate.isEmpty() && transactionDate.equals(transaction.path("transaction_date").asText()));
  }
 }

 private void provision(long id, Map<String,Object> r) {
  String base = "/bank-accounts/" + r.get("bank_id");
  String code = (String) r.get("code");
  long amount = ((Number) r.get("amount")).longValue();
  JsonNode created=null;
  // If create timed out, always look up the persistent code before resending it.
  if(Boolean.TRUE.equals(r.get("create_attempted"))){
   for(int page=1;page<=100;page++){
    var list=api.call("GET",base+"/orders?page="+page+"&per_page=100",null,null);
    for(var n:list.path("data"))if(code.equals(n.path("order_code").asText()))created=n;
    if(created!=null||!list.path("meta").path("pagination").path("has_more").asBoolean())break;
    if(page==100)throw new IllegalStateException("Order lookup incomplete");
   }
  }
  if(created==null&&"CANCELLED".equals(store.db.queryForObject("SELECT status FROM shop_order WHERE id=?",String.class,id)))return;
  if(created==null){
   store.db.update("UPDATE sepay_va_order SET create_attempted=TRUE WHERE order_id=?",id);
   created=api.call("POST",base+"/orders",Map.of("order_code",code,"amount",amount,"with_qrcode",1),null).path("data");
  }
  if(!code.equals(created.path("order_code").asText())||SepayVaApi.amount(created,"amount")!=amount)throw new IllegalStateException("VA identity mismatch");
  String remote=SepayVaApi.uuid(created,"id");String va=created.path("va_number").asText();
  if(va.isBlank()&&created.path("va").isArray()&&created.path("va").size()==1)va=created.path("va").get(0).path("va_number").asText();
  if(!va.matches("[A-Za-z0-9]{4,50}"))throw new IllegalStateException("Invalid VA");
  store.db.update("UPDATE sepay_va_order SET remote_id=?,va_number=?,bank_name=?,account_name=?,qr_url=? WHERE order_id=?",remote,va,created.path("bank_name").asText(),created.path("va_holder_name").asText(created.path("account_holder_name").asText()),safeQr(created.path("qr_code_url").asText()),id);

 }


 private boolean reconcile(long id, Map<String,Object> r, List<Event> events) {
  String base = "/bank-accounts/" + r.get("bank_id");
  String code = (String) r.get("code");
  long amount = ((Number) r.get("amount")).longValue();
  String remote=(String)r.get("remote_id");
  JsonNode detail=api.call("GET",base+"/orders/"+remote,null,null).path("data");
  if(!remote.equals(SepayVaApi.uuid(detail,"id"))||!code.equals(detail.path("order_code").asText())||SepayVaApi.amount(detail,"amount")!=amount)throw new IllegalStateException("VA mismatch");
  boolean sameVa=false;
  for(var n:detail.path("va"))if(r.get("va_number").equals(n.path("va_number").asText()))sameVa=true;
  if(!sameVa)throw new IllegalStateException("VA account mismatch");
  long paid=SepayVaApi.amount(detail,"paid_amount");String status=detail.path("status").asText();
  if(!Set.of("Pending","Paid","Partially","Cancelled").contains(status)||paid<0||(paid>=amount&&!"Paid".equals(status)))throw new IllegalStateException("Invalid VA state");
  List<Map<String,Object>> receipts=new ArrayList<>();long sum=0;
  var matched = new HashSet<Long>();
  if(paid>0){
   for(int page=1;page<=100;page++){
    JsonNode list=api.call("GET","/transactions?bank_account_id="+r.get("bank_id")+"&transfer_type=in&page="+page+"&per_page=100",null,null);
    for(var n:list.path("data"))if(r.get("va_number").equals(n.path("va").asText())&&r.get("bank_id").equals(n.path("bank_account_id").asText())&&"in".equals(n.path("transfer_type").asText())){
     long v=SepayVaApi.amount(n,"amount_in");if(v<=0||SepayVaApi.amount(n,"amount_out")!=0)throw new IllegalStateException("Invalid receipt");
     receipts.add(Map.of("id",SepayVaApi.transactionId(n),"amount",v));sum=Math.addExact(sum,v);
     for (var event : events) if (event.matches(n, v)) matched.add(event.id());
    }
    if(!list.path("meta").path("pagination").path("has_more").asBoolean())break;
    if(page==100)throw new IllegalStateException("Transaction lookup incomplete");
   }
   if(sum!=paid)throw new IllegalStateException("Awaiting matching receipts");
  }


  store.received(id,paid,receipts);
  for (long transactionId : matched) {
   store.db.update("UPDATE sepay_va_webhook SET processed_at=CURRENT_TIMESTAMP WHERE transaction_id=?", transactionId);
  }
  return matched.size() == events.size();
 }

 static String safeQr(String value){
  try{var u=java.net.URI.create(value);return "https".equals(u.getScheme())&&"vietqr.app".equals(u.getHost())&&u.getUserInfo()==null&&u.getPort()==-1?value:null;}catch(Exception e){return null;}
 }
}
