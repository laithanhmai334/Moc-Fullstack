package vn.moc.order;

import org.springframework.jdbc.core.JdbcTemplate;
import vn.moc.common.ApiException;

final class FaultPolicy {
  static final int WARNING = 3;
  static final int COD_LIMIT = 5;
  static final String WINDOW = "created_at > CURRENT_TIMESTAMP - INTERVAL '720 hours'";

  static int recent(JdbcTemplate db, long user, String role) {
    return db.queryForObject("""
        SELECT count(*) FROM order_fault WHERE user_id=? AND role=? AND revoked_at IS NULL AND
        """ + WINDOW, Integer.class, user, role);
  }

  static boolean blocked(JdbcTemplate db, Long user) {
    return user != null && recent(db, user, "CUSTOMER") >= COD_LIMIT;
  }

  static void checkPayment(JdbcTemplate db, Long user, String method) {
    if ((method == null || "COD".equals(method)) && blocked(db, user))
      throw ApiException.bad("Tạm khóa COD do có từ 5 lỗi trong 30 ngày. Vui lòng chọn chuyển khoản.");
  }

  static void warnIfNeeded(JdbcTemplate db, long order, long user, String role) {
    int count = recent(db, user, role);
    String kind = "CUSTOMER".equals(role) && count >= COD_LIMIT ? "FAULT_COD"
        : count >= WARNING ? "FAULT_WARNING" : "FAULT_CONFIRMED";
    notifyUser(db, order, user, kind);
  }

  static void notifyUser(JdbcTemplate db, long order, long user, String kind) {
    db.update("INSERT INTO order_notification(order_id,audience,recipient_id,kind) VALUES(?,'PERSONAL',?,?)",
        order, user, kind);
  }
}
