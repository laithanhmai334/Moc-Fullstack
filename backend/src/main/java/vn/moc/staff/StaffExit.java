package vn.moc.staff;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@RestController
public class StaffExit {
  private final JdbcTemplate db;
  public StaffExit(JdbcTemplate db) { this.db = db; }

  record Entry(long id, String name, String role, OffsetDateTime endedAt, String admin) {}

  @GetMapping("/api/admin/staff/exits")
  List<Entry> recent() {
    return db.query("""
        SELECT e.id,u.name,e.role,e.ended_at,a.name FROM staff_exit e
        JOIN app_user u ON u.id=e.user_id JOIN app_user a ON a.id=e.admin_id
        ORDER BY e.id DESC LIMIT 50
        """, (r,n) -> new Entry(r.getLong(1),r.getString(2),r.getString(3),
            r.getObject(4,OffsetDateTime.class),r.getString(5)));
  }

  @PostMapping("/api/admin/staff/{id}/exit")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void exit(@PathVariable long id, @AuthenticationPrincipal CurrentUser admin) {
    finish(id,admin.id(),false);
  }

  @Transactional
  public void finish(long id, long admin, boolean employeeOnly) {
    String role = db.queryForList("""
        SELECT role FROM app_user WHERE id=? AND role IN ('EMPLOYEE','SHIPPER') FOR UPDATE
        """,String.class,id).stream().findFirst().orElseThrow(ApiException::missing);
    if (employeeOnly && !"EMPLOYEE".equals(role)) throw ApiException.missing();
    if (db.queryForObject("""
        SELECT EXISTS(SELECT FROM staff_shift WHERE user_id=? AND clock_in IS NOT NULL AND clock_out IS NULL)
        """,Boolean.class,id)) throw ApiException.bad("Cần chấm công ra trước khi nghỉ việc.");
    if (db.queryForObject("""
        SELECT EXISTS(SELECT FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
          WHERE d.successor=? OR (d.shipper_id=? AND
            (d.custody IN ('WITH_SHIPPER','RETURN_REQUESTED','RETURN_PENDING','TRANSFER_PENDING')
             OR (d.status='ASSIGNED' AND o.status<>'CANCELLED'))))
        OR EXISTS(SELECT FROM order_exchange WHERE status='APPROVED'
          AND ((return_shipper_id=? AND return_picked_up_at IS NULL) OR replacement_shipper_id=?))
        """,Boolean.class,id,id,id,id)) throw ApiException.bad("Cần bàn giao hàng hoặc phân công lại đơn giao, thu hồi và đổi hàng.");
    if (db.queryForObject("SELECT EXISTS(SELECT FROM cod_outstanding WHERE shipper_id=?)",Boolean.class,id))
      throw ApiException.bad("Cần đối soát xong COD trước khi nghỉ việc.");
    db.update("INSERT INTO staff_exit(user_id,role,admin_id) VALUES (?,?,?)",id,role,admin);
    db.update("""
        DELETE FROM staff_shift WHERE user_id=? AND clock_in IS NULL
          AND work_date+ends > (statement_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')
        """,id);
    db.update("UPDATE app_user SET role='CUSTOMER' WHERE id=?",id);
    db.update("DELETE FROM auth_session WHERE user_id=?",id);
  }
}
