package vn.moc.order;

import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;

@Service
public class BankPaymentService {
  private final JdbcTemplate db;
  private final String bank, number, name;
  private final SepayConfig sepay;
  public BankPaymentService(JdbcTemplate db,
      @Value("${moc.payment.bank-name:}") String bank,
      @Value("${moc.payment.account-number:}") String number,
      @Value("${moc.payment.account-name:}") String name, SepayConfig sepay) {
    this.sepay=sepay; this.db=db; this.bank=bank.trim(); this.number=number.trim(); this.name=name.trim();
  }
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  private SepayVaConfig vaConfig;
  @org.springframework.beans.factory.annotation.Autowired(required=false)
  private SepayVaStore vaStore;
  private boolean vaEnabled(){return vaConfig!=null&&vaConfig.enabled;}
  public record Options(boolean bankTransferEnabled, boolean sepayEnabled, boolean codBlocked) {}
  public Options options(Long user) {
    return new Options(false, vaEnabled() || sepay.enabled(), FaultPolicy.blocked(db, user));
  }
  public void validateMethod(String method) {
    if (method!=null && !Set.of("COD","SEPAY").contains(method))
      throw ApiException.bad("Phương thức thanh toán không hợp lệ");
    if ("SEPAY".equals(method) && !vaEnabled() && !sepay.enabled())
      throw ApiException.bad("SePay Sandbox chưa được cấu hình");
    if ("BANK_TRANSFER".equals(method) && !options(null).bankTransferEnabled())
      throw ApiException.bad("Cửa hàng chưa cấu hình tài khoản chuyển khoản");
  }
  // Called inside OrderService.place transaction; old clients default to COD.
  public void create(long id, String method) {
    String m=method==null ? "COD" : method;
    boolean transfer=m.equals("BANK_TRANSFER");
    db.update("""
      INSERT INTO order_payment(order_id,method,status,bank_name,account_number,account_name,transfer_content)
      VALUES (?,?,'UNPAID',?,?,?,?)
      """, id,m,transfer?bank:null,transfer?number:null,transfer?name:null,transfer?"MOC"+id:null);
    if(m.equals("SEPAY")&&vaEnabled())vaStore.register(id,vaConfig.bank);
  }
  private void lockOrder(long id, Long owner) {
    var rows=db.query("SELECT id FROM shop_order WHERE id=?"+
      (owner==null?"":" AND user_id=?")+" FOR UPDATE", (r,n)->r.getLong(1),
      owner==null?new Object[]{id}:new Object[]{id,owner});
    if(rows.isEmpty()) throw ApiException.missing();
  }
  @Transactional
  public void report(long id, long owner) {
    lockOrder(id,owner);
    int n=db.update("""
      UPDATE order_payment SET status='REPORTED',reported_at=COALESCE(reported_at,CURRENT_TIMESTAMP)
      WHERE order_id=? AND method='BANK_TRANSFER' AND status IN ('UNPAID','REPORTED')
      """,id);
    if(n==0) throw ApiException.bad("Đơn không chờ thông báo chuyển khoản");
  }
  @Transactional
  public void confirm(long id, long admin, String reference) {
    lockOrder(id,null);
    var p=db.queryForMap("SELECT method,status,transaction_ref FROM order_payment WHERE order_id=?",id);
    String ref=reference.trim().toUpperCase(java.util.Locale.ROOT);
    if(!"BANK_TRANSFER".equals(p.get("method"))) throw ApiException.bad("Đơn không thanh toán chuyển khoản");
    if("PAID".equals(p.get("status"))) {
      if(ref.equals(p.get("transaction_ref"))) return;
      throw ApiException.bad("Đơn đã được xác nhận thanh toán");
    }
    try {
      db.update("""
        UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP,
          confirmed_by=?,transaction_ref=? WHERE order_id=? AND status IN ('UNPAID','REPORTED')
        """,admin,ref,id);
    } catch(DuplicateKeyException e) {
      throw ApiException.bad("Mã giao dịch đã dùng cho đơn khác");
    }
  }
  public void codDelivered(long id) {
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=? AND method='COD' AND status='UNPAID'",id);
  }
}
