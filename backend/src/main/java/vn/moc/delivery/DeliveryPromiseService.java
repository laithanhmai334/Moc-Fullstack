package vn.moc.delivery;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;
import vn.moc.order.OrderRepository;

@Service
public class DeliveryPromiseService {
  public static final long DISCOUNT = 15_000;
  private static final Window HCM_WINDOW = new Window(1, 2);
  private final JdbcTemplate db;
  private final OrderRepository orders;

  public DeliveryPromiseService(JdbcTemplate db, OrderRepository orders) {
    this.db = db;
    this.orders = orders;
  }

  public void create(long orderId, String zone) {
    var window = estimate(zone);
    db.update("INSERT INTO moc_delivery_promise(order_id,min_days,max_days) VALUES(?,?,?)",
        orderId, window.minDays(), window.maxDays());
  }

  public record Window(int minDays, int maxDays) {}

  public Window estimate(String zone) {
    return "HCM".equals(zone) ? HCM_WINDOW : new Window(3, 5);
  }

  public static Window replacementEstimate(Integer originalMinDays) {
    // The original checkout persists the delivery window, which identifies the zone.
    return Integer.valueOf(HCM_WINDOW.minDays()).equals(originalMinDays) ? HCM_WINDOW : new Window(3, 4);
  }

  public void attempt(long orderId, String outcome, String note) {
    db.update("""
        INSERT INTO moc_delivery_attempt(order_id,outcome,note)
        SELECT order_id,?,? FROM moc_delivery_promise WHERE order_id=?
        """, outcome, note, orderId);
  }

  private static final String ELIGIBLE = """
      d.deadline <= CURRENT_TIMESTAMP
      AND d.status IN ('PENDING','CONFIRMED','SHIPPING','DELIVERED')
      AND NOT EXISTS (
        SELECT 1 FROM moc_delivery_attempt a
        WHERE a.order_id=d.order_id AND a.attempted_at<d.deadline
          AND a.outcome IN ('DELIVERED','CUSTOMER_RESCHEDULED','CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED')
      )
      """;

  public Map<String,Object> read(long id, long user) {
    orders.get(id, user);
    var result = db.queryForList("""
        SELECT d.eta_from,d.promised_date,d.revised_eta,d.revision_reason,
               v.expires_at,v.redeemed_order_id,
               (v.source_order_id IS NULL AND COALESCE((
        """ + ELIGIBLE + """
        ),FALSE)) AS claimable
        FROM moc_delivery_dates d LEFT JOIN moc_late_voucher v ON v.source_order_id=d.order_id
        WHERE d.order_id=?
        """, id).stream().findFirst().orElse(Map.of());
    if (!result.isEmpty()) result.put("attempts", db.queryForList("""
        SELECT attempted_at,outcome,note FROM moc_delivery_attempt WHERE order_id=? ORDER BY id
        """, id));
    return result;
  }

  @Transactional
  public Map<String,Object> claim(long id, long user) {
    orders.lockOrder(id);
    orders.get(id, user);
    db.update("""
        INSERT INTO moc_late_voucher(source_order_id,user_id)
        SELECT d.order_id,d.user_id FROM moc_delivery_dates d WHERE d.order_id=? AND
        """ + ELIGIBLE + " ON CONFLICT (source_order_id) DO NOTHING", id);
    var result = read(id, user);
    if (result.get("expires_at") == null) throw ApiException.bad("Đơn chưa đủ điều kiện nhận voucher giao trễ");
    return result;
  }

  public List<Long> available(long user) {
    return db.queryForList("""
        SELECT source_order_id FROM moc_late_voucher
        WHERE user_id=? AND redeemed_order_id IS NULL AND expires_at>CURRENT_TIMESTAMP
        ORDER BY expires_at,source_order_id
        """, Long.class, user);
  }

  public void redeem(long source, long user, long orderId) {
    if (db.update("""
        UPDATE moc_late_voucher SET redeemed_order_id=?
        WHERE source_order_id=? AND user_id=? AND redeemed_order_id IS NULL AND expires_at>CURRENT_TIMESTAMP
        """, orderId, source, user) != 1) {
      throw ApiException.bad("Voucher không khả dụng. Vui lòng chọn lại voucher");
    }
  }

  public boolean available(long source, long user) {
    return Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM moc_late_voucher WHERE source_order_id=? AND user_id=?
          AND redeemed_order_id IS NULL AND expires_at>CURRENT_TIMESTAMP)
        """, Boolean.class, source, user));
  }

  private void requireStaff(long admin) {
    if (db.queryForObject("SELECT COUNT(*) FROM app_user WHERE id=? AND role IN ('ADMIN','EMPLOYEE')", Integer.class, admin) != 1)
      throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "Cần quyền quản trị");
  }

  public Map<String,Object> adminDates(long id, long admin) {
    requireStaff(admin);
    return db.queryForList("""
        SELECT eta_from, promised_date, revised_eta
        FROM moc_delivery_dates WHERE order_id=?
        """, id).stream().findFirst().orElse(Map.of());
  }

  @Transactional
  public void revise(long id, long admin, LocalDate date, String reason) {
    requireStaff(admin);
    if (date.isBefore(LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))))
      throw ApiException.bad("Ngày dự kiến mới phải từ hôm nay trở đi");
    orders.lockOrder(id);
    if (db.update("""
        UPDATE moc_delivery_promise SET revised_eta=?, revision_reason=?
        WHERE order_id=? AND EXISTS (
          SELECT 1 FROM shop_order WHERE id=? AND status IN ('CONFIRMED','SHIPPING')
        )
        """, date, reason.trim(), id, id) != 1) {
      throw ApiException.bad("Chỉ cập nhật dự kiến cho đơn có cam kết và đang xử lý giao hàng");
    }
  }
}
