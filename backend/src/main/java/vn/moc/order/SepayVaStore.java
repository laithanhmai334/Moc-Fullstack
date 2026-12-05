package vn.moc.order;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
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
  if(paid<prior||paid<0||paid>total)throw new IllegalStateException("Payment amount mismatch");
  for(var item:receipts){String tid=(String)item.get("id");long value=((Number)item.get("amount")).longValue();
   var old=db.queryForList("SELECT order_id,amount FROM sepay_va_receipt WHERE transaction_id=?",tid);
   if(old.isEmpty())db.update("INSERT INTO sepay_va_receipt(transaction_id,order_id,amount) VALUES (?,?,?)",tid,id,value);
   else if(((Number)old.get(0).get("order_id")).longValue()!=id||((Number)old.get(0).get("amount")).longValue()!=value)throw new IllegalStateException("Receipt reused");
  }
  Long sum=db.queryForObject("SELECT COALESCE(SUM(amount),0) FROM sepay_va_receipt WHERE order_id=?",Long.class,id);
  if(sum!=paid)throw new IllegalStateException("Receipt total mismatch");
  db.update("UPDATE sepay_va_order SET paid_amount=?,last_error=NULL WHERE order_id=?",paid,id);
  if(paid==total)db.update("UPDATE order_payment SET status='PAID',paid_at=COALESCE(paid_at,CURRENT_TIMESTAMP),transaction_ref=? WHERE order_id=? AND method='SEPAY'","VA:"+r.get("remote_id"),id);
 });}
}
