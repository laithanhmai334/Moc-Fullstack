package vn.moc.delivery;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vn.moc.common.ApiException;

@Service
public class ShipperAvailability {
  private final JdbcTemplate db;
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  public ShipperAvailability(JdbcTemplate db) { this.db = db; }

  public record Window(LocalDate from, LocalDate to) {
    public Window {
      var today = LocalDate.now(VIETNAM);
      if (to == null) to = today;
      if (from == null || from.isAfter(to)) from = to;
      if (from.isBefore(today)) from = today;
    }
  }

  public Window orderWindow(long id) {
    return db.query("""
        SELECT coalesce(d.redelivery_date,p.eta_from),
          CASE WHEN d.redelivery_date IS NOT NULL
            THEN greatest(d.redelivery_date,(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date)
            ELSE coalesce(p.revised_eta,p.promised_date) END
        FROM shop_order o LEFT JOIN moc_delivery_dates p ON p.order_id=o.id
        LEFT JOIN order_delivery d ON d.order_id=o.id WHERE o.id=?
        """,(r,n)->new Window(r.getObject(1,LocalDate.class),r.getObject(2,LocalDate.class)),id)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  public record Candidate(long id,String name,String email,String hours,boolean codBlocked) {}
  public record Options(LocalDate from,LocalDate to,List<Candidate> shippers) {}

  public Options options(Window window,String query) {
    return options(window,query,false);
  }

  public Options options(Window window,String query,boolean cod) {
    return new Options(window.from(),window.to(),match(window,query,null,cod));
  }

  private List<Candidate> match(Window window,String query,Long id,boolean cod) {
    String term = query.strip().toLowerCase(Locale.ROOT);
    if (term.length()>100) throw ApiException.bad("Từ khóa tối đa 100 ký tự");
    if (window.to().isBefore(window.from())) throw ApiException.bad("Lịch giao đã qua. Vui lòng cập nhật ngày dự kiến.");
    return db.query("""
        SELECT u.id,u.name,u.email,
          string_agg(to_char(s.work_date,'DD/MM') || ' ' || to_char(s.starts,'HH24:MI') || '–' ||
              to_char(s.ends,'HH24:MI'), ', ' ORDER BY s.work_date,s.starts),
          ? AND EXISTS (SELECT 1 FROM cod_shipper_status c WHERE c.shipper_id=u.id
            AND (c.time_blocked OR c.amount_blocked)) AS cod_blocked
        FROM eligible_staff u JOIN staff_shift s ON u.id=s.user_id
        WHERE NOT EXISTS (SELECT 1 FROM parcel_clock pc WHERE pc.shipper_id=u.id AND pc.stage=4)
          AND u.role='SHIPPER' AND (?::bigint IS NULL OR u.id=?)
          AND (position(? IN lower(u.name))>0 OR position(? IN lower(u.email))>0)
          AND s.work_date BETWEEN ? AND ? AND s.clock_out IS NULL
          AND s.work_date+s.ends > (statement_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')
          AND coalesce(s.leave_status,'') <> 'APPROVED'
        GROUP BY u.id,u.name,u.email HAVING count(DISTINCT s.work_date)=?::date-?::date+1
        ORDER BY cod_blocked,u.name,u.id LIMIT 50
        """,(r,n)->new Candidate(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5)),
        cod,id,id,term,term,window.from(),window.to(),window.to(),window.from());
  }

  public void requireUnblocked(long shipper) {
    if (Boolean.TRUE.equals(db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM parcel_clock WHERE shipper_id=? AND stage=4)",Boolean.class,shipper)))
      throw ApiException.bad("Cần giải trình đơn giao quá hạn trước khi nhận đơn mới");
  }

  public void require(long shipper,Window window) {
    // Recheck after locking, even if the dropdown was just loaded.
    if (db.queryForList("SELECT id FROM app_user WHERE id=? FOR UPDATE",shipper).isEmpty()
        || match(window,"",shipper,false).isEmpty())
      throw ApiException.bad("Shipper chưa được duyệt hoặc không có ca rảnh vào từng ngày trong lịch giao");
  }
}
