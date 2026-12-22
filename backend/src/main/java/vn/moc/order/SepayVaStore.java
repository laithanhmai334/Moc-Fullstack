package vn.moc.order;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import vn.moc.common.ApiException;
@Component
public class SepayVaStore {
 final JdbcTemplate db;final TransactionTemplate tx;
 public SepayVaStore(JdbcTemplate db,PlatformTransactionManager tm){this.db=db;tx=new TransactionTemplate(tm);}
 // Called by BankPaymentService.create inside the existing order placement transaction.
 public void register(long id,String bank){
  long amount=db.queryForObject("SELECT total FROM shop_order WHERE id=?",Long.class,id);
  db.update("INSERT INTO sepay_va_order(order_id,bank_id,code,amount) VALUES (?,?,?,?)",id,bank,"MC"+UUID.randomUUID().toString().replace("-","").substring(0,13).toUpperCase(Locale.ROOT),amount);
 }
 public Map<String,Object> row(long id){return db.queryForMap("SELECT * FROM sepay_va_order WHERE order_id=?",id);}

 public void requestReconciliation(long id, long adminId) {
  tx.executeWithoutResult(status -> {
   var orders = db.queryForList("SELECT id FROM shop_order WHERE id=? FOR UPDATE", Long.class, id);
   if (orders.isEmpty()) throw ApiException.missing();
   var va = db.queryForList("SELECT remote_id,manual_check_pending FROM sepay_va_order WHERE order_id=?", id);
   if (va.isEmpty()) throw ApiException.missing();
   if (va.get(0).get("remote_id") == null) throw ApiException.bad("Đơn chưa có tài khoản VA để đối soát");
   if (Boolean.TRUE.equals(va.get(0).get("manual_check_pending"))) return;
   int scheduled = db.update("""
       UPDATE sepay_va_order SET manual_check_pending=TRUE,manual_failures=0,manual_check_by=?,
         manual_check_at=statement_timestamp(),next_check=statement_timestamp(),lease_token=NULL
       WHERE order_id=? AND (lease_token IS NULL OR next_check<=statement_timestamp())
       """, adminId, id);
   if (scheduled == 0) throw new ApiException(HttpStatus.CONFLICT, "Đang đối soát với SePay. Vui lòng kiểm tra lại sau.");
   db.update("""
       UPDATE sepay_va_webhook SET attempts=0
       WHERE order_id=? AND processed_at IS NULL AND attempts>=10
       """, id);
  });
 }
 public void acceptWebhook(String bank, SepayVaWebhookController.Transfer transfer) {
  tx.executeWithoutResult(status -> {
   String va = Objects.toString(transfer.subAccount(), "").strip();
   String code = Objects.toString(transfer.code(), "").strip();
   if (va.isBlank() && code.isBlank()) return;
   var candidates = db.queryForList("""
       SELECT order_id FROM sepay_va_order WHERE bank_id=?
       AND ((va_number=? AND ?<>'') OR (code=? AND ?<>'' AND (va_number IS NULL OR ?='')))
       """, Long.class, bank, va, va, code, code, va);
   if (candidates.isEmpty()) return;
   if (candidates.size() != 1) throw vn.moc.common.ApiException.bad("Tài khoản ảo không khớp đơn hàng");
   long id = candidates.get(0);
   db.queryForObject("SELECT id FROM shop_order WHERE id=? FOR UPDATE", Long.class, id);
   String reference = Objects.toString(transfer.referenceCode(), "").strip();
   String date = Objects.toString(transfer.transactionDate(), "").strip();
   if (reference.isBlank() && date.isBlank())
    throw vn.moc.common.ApiException.bad("Giao dịch thiếu mã tham chiếu và thời điểm");
   int queued = db.update("""
       INSERT INTO sepay_va_webhook(transaction_id,order_id,amount,reference,transaction_date)
       VALUES(?,?,?,?,?) ON CONFLICT(transaction_id) DO UPDATE SET attempts=0
       WHERE sepay_va_webhook.order_id=EXCLUDED.order_id AND sepay_va_webhook.amount=EXCLUDED.amount
         AND sepay_va_webhook.reference=EXCLUDED.reference AND sepay_va_webhook.transaction_date=EXCLUDED.transaction_date
         AND sepay_va_webhook.processed_at IS NULL AND sepay_va_webhook.attempts>=10
       """, transfer.id(), id, transfer.transferAmount(), reference, date);
   if (queued > 0) db.update("""
       UPDATE sepay_va_order SET next_check=CURRENT_TIMESTAMP WHERE order_id=? AND lease_token IS NULL
       """, id);
  });
 }

 public void received(long id,long paid,List<Map<String,Object>> receipts){tx.executeWithoutResult(s->{
  db.queryForObject("SELECT id FROM shop_order WHERE id=? FOR UPDATE",Long.class,id);
  var r=row(id);long prior=((Number)r.get("paid_amount")).longValue();long total=((Number)r.get("amount")).longValue();
  long refunded=((Number)r.get("refunded_amount")).longValue();
  if(paid<prior||paid<0)throw new IllegalStateException("Payment amount mismatch");
  for(var item:receipts){String tid=(String)item.get("id");long value=((Number)item.get("amount")).longValue();
   var old=db.queryForList("SELECT order_id,amount FROM sepay_va_receipt WHERE transaction_id=?",tid);
   if(old.isEmpty())db.update("INSERT INTO sepay_va_receipt(transaction_id,order_id,amount) VALUES (?,?,?)",tid,id,value);
   else if(((Number)old.get(0).get("order_id")).longValue()!=id||((Number)old.get(0).get("amount")).longValue()!=value)throw new IllegalStateException("Receipt reused");
  }
  Long sum=db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM sepay_va_receipt WHERE order_id=?",Long.class,id);
  if(sum!=paid)throw new IllegalStateException("Receipt total mismatch");
  db.update("UPDATE sepay_va_order SET paid_amount=?,last_error=? WHERE order_id=?",paid,
      paid-refunded>total ? "Đã nhận dư tiền, cần đối soát" : null,id);
  if(paid-refunded==total)markPaid(id, r.get("remote_id"));
 });}

 private void markPaid(long id, Object remoteId) {
  db.update("""
      UPDATE order_payment SET status='PAID',paid_at=COALESCE(paid_at,CURRENT_TIMESTAMP),transaction_ref=?
      WHERE order_id=? AND method='SEPAY'
      """, "VA:"+remoteId, id);
 }

 private static final String REFUND_PENDING = """
     EXISTS (SELECT 1 FROM sepay_va_refund r WHERE r.order_id=v.order_id AND r.status IN ('NEW','pending'))
     """;

 static final String EXTERNAL_REFUND_DUE = """
     CASE WHEN NOT v.manual_check_pending AND NOT (%s)
       AND NOT EXISTS (SELECT 1 FROM sepay_va_webhook w WHERE w.order_id=v.order_id AND w.processed_at IS NULL)
       THEN GREATEST(0, v.paid_amount-v.refunded_amount-
         CASE WHEN o.status='CANCELLED' THEN 0 ELSE v.amount END)
       ELSE 0 END
     """.formatted(REFUND_PENDING);

 void recordExternalRefund(long id, long staff, long amount, String reference, String note) {
  recordExternalRefund(id, staff, amount, reference, note, false);
 }

 void recordExternalRefund(long id, long staff, long amount, String reference, String note, boolean resolvingDispute) {
  tx.executeWithoutResult(status -> {
   db.query("SELECT id FROM shop_order WHERE id=? FOR UPDATE", (rs, n) -> rs.getLong(1), id)
       .stream().findFirst().orElseThrow(ApiException::missing);
   if (!resolvingDispute && Boolean.TRUE.equals(db.queryForObject("""
       SELECT EXISTS (SELECT 1 FROM order_dispute WHERE order_id=? AND kind='REFUND'
         AND state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND'))
       """, Boolean.class, id))) throw ApiException.bad("Hoàn tiền tại yêu cầu đối chiếu đang mở");
   var saved = db.query("""
       SELECT order_id,amount,note FROM sepay_external_refund WHERE reference=?
       """, (rs, n) -> rs.getLong(1)==id && rs.getLong(2)==amount && rs.getString(3).equals(note), reference);
   if (!saved.isEmpty()) {
    if (saved.get(0)) return;
    throw ApiException.bad("Mã giao dịch hoàn tiền đã được ghi nhận");
   }
   var rows = db.query("""
       SELECT %s AS due,o.status,v.remote_id FROM sepay_va_order v
       JOIN shop_order o ON o.id=v.order_id WHERE v.order_id=?
       """.formatted(EXTERNAL_REFUND_DUE), (rs, n) -> new RefundDue(rs.getLong(1), rs.getString(2), rs.getString(3)), id);
   if (rows.isEmpty() || rows.get(0).amount()!=amount || amount<=0)
    throw ApiException.bad("Khoản hoàn tiền đã thay đổi hoặc vẫn đang được đối soát. Vui lòng tải lại.");
   int inserted = db.update("""
       INSERT INTO sepay_external_refund(reference,order_id,amount,note,recorded_by)
       VALUES (?,?,?,?,?) ON CONFLICT (reference) DO NOTHING
       """, reference,id,amount,note,staff);
   if (inserted!=1) throw ApiException.bad("Mã giao dịch hoàn tiền đã được ghi nhận");
   db.update("UPDATE sepay_va_order SET refunded_amount=refunded_amount+?,last_error=NULL WHERE order_id=?",
       amount,id);
   if (!"CANCELLED".equals(rows.get(0).status())) markPaid(id,rows.get(0).remoteId());
  });
 }

 private record RefundDue(long amount, String status, String remoteId) {}
}
