package vn.moc.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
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
class FaultController {
  private static final String ADMIN = "/api/admin/employees/faults";
  private static final String GUEST = "/api/guest/orders/{order}/faults";
  private final JdbcTemplate db;
  private final OrderRepository orders;

  FaultController(JdbcTemplate db, OrderRepository orders) {
    this.db = db;
    this.orders = orders;
  }

  record Fault(long id, long orderId, String role, Long userId, String name, String note,
      OffsetDateTime createdAt, String severity, String appealNote, String appealResult,
      String revokeNote, OffsetDateTime revokedAt) {}
  record Summary(long userId, String name, String role, long total, long recent, long minor, long major, long critical) {}
  record Pending(long id, long orderId, String role, String name, String incident, String note, OffsetDateTime createdAt) {}
  record History(List<Fault> items, int recent, boolean warning, boolean codBlocked) {}
  record Note(@NotBlank @Size(max=500) String note) {}

  private static int offset(int page) {
    if (page < 0 || page > 10000) throw ApiException.bad("Trang không hợp lệ");
    return page * 25;
  }

  private List<Fault> rows(String filter, Object... args) {
    return db.query("""
        SELECT f.dispute_id,q.order_id,f.role,f.user_id,u.name,q.decision_note,f.created_at,f.severity,
               f.appeal_note,f.appeal_result,f.revoke_note,f.revoked_at
        FROM order_fault f JOIN order_dispute q ON q.id=f.dispute_id
        LEFT JOIN app_user u ON u.id=f.user_id
        """ + filter + " ORDER BY f.created_at DESC,f.dispute_id DESC LIMIT 26 OFFSET ?",
        (rs,n) -> new Fault(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getObject(4,Long.class),
            rs.getString(5),rs.getString(6),rs.getObject(7,OffsetDateTime.class),rs.getString(8),
            rs.getString(9),rs.getString(10),rs.getString(11),rs.getObject(12,OffsetDateTime.class)), args);
  }

  @GetMapping(ADMIN)
  List<Fault> all(@RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="false") boolean appeals) {
    return rows(appeals ? "WHERE f.appealed_at IS NOT NULL AND f.reviewed_at IS NULL AND f.revoked_at IS NULL" : "",
        offset(page));
  }

  @GetMapping(ADMIN + "/pending")
  List<Pending> pending(@RequestParam(defaultValue="0") int page) {
    return db.query("""
        SELECT q.id,q.order_id,COALESCE(q.fault_role,'SHIPPER'),u.name,q.incident,q.note,q.created_at
        FROM order_dispute q LEFT JOIN app_user u ON u.id=q.subject_id
        WHERE q.kind IN ('DELIVERY_FAULT','NOT_RECEIVED') AND q.state='OPEN'
        ORDER BY q.order_id,q.incident,q.id LIMIT 26 OFFSET ?
        """, (rs,n) -> new Pending(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),
            rs.getString(5),rs.getString(6),rs.getObject(7,OffsetDateTime.class)), offset(page));
  }

  @GetMapping(ADMIN + "/summary")
  List<Summary> summary(@RequestParam(defaultValue="0") int page) {
    return db.query("""
        SELECT f.user_id,u.name,f.role,count(*),count(*) FILTER (WHERE %s),
          count(*) FILTER (WHERE severity='MINOR'),count(*) FILTER (WHERE severity='MAJOR'),
          count(*) FILTER (WHERE severity='CRITICAL')
        FROM order_fault f JOIN app_user u ON u.id=f.user_id WHERE f.revoked_at IS NULL
        GROUP BY f.user_id,u.name,f.role ORDER BY 5 DESC,4 DESC,1,3 LIMIT 26 OFFSET ?
        """.formatted("f." + FaultPolicy.WINDOW), (rs,n) -> new Summary(rs.getLong(1),rs.getString(2),
            rs.getString(3),rs.getLong(4),rs.getLong(5),rs.getLong(6),rs.getLong(7),rs.getLong(8)), offset(page));
  }

  @GetMapping("/api/faults")
  History mine(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue="0") int page) {
    int recent = FaultPolicy.recent(db, user.id(), user.role());
    return new History(rows("WHERE f.user_id=?", user.id(), offset(page)), recent, recent >= FaultPolicy.WARNING,
        FaultPolicy.blocked(db, user.id()));
  }

  @GetMapping(GUEST)
  History guest(@PathVariable long order, HttpServletRequest request) {
    orders.getGuest(order, GuestOrderController.requireProof(request, order));
    return new History(rows("WHERE f.role='CUSTOMER' AND f.user_id IS NULL AND q.order_id=?", order, 0),
        0, false, false);
  }

  @PostMapping({"/api/faults/{id}/appeal", GUEST + "/{id}/appeal"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void appeal(@PathVariable long id, @PathVariable(required=false) Long order, @Valid @RequestBody Note body,
      @AuthenticationPrincipal CurrentUser actor, HttpServletRequest request) {
    if (order != null) {
      orders.lockOrder(order);
      orders.getGuest(order, GuestOrderController.requireProof(request, order));
    }
    var ids = db.query("""
        UPDATE order_fault f SET appeal_note=?,appealed_at=now() FROM order_dispute q
        WHERE f.dispute_id=q.id AND q.id=? AND f.revoked_at IS NULL AND f.appealed_at IS NULL AND
        """ + (order == null ? "f.user_id=?" : "f.user_id IS NULL AND f.role='CUSTOMER' AND q.order_id=?")
        + " RETURNING q.order_id", (rs,n) -> rs.getLong(1), body.note().strip(), id, order == null ? actor.id() : order);
    if (ids.isEmpty()) throw ApiException.bad("Không thể khiếu nại quyết định này");
    db.update("INSERT INTO order_notification(order_id,audience,kind) VALUES(?,'ADMIN','FAULT_APPEAL')", ids.get(0));
  }

  enum Action { UPHOLD, REVOKE }

  @PostMapping(ADMIN + "/{id}/{action}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void review(@PathVariable long id, @PathVariable Action action, @Valid @RequestBody Note body,
      @AuthenticationPrincipal CurrentUser admin) {
    record Subject(long order, Long user, boolean pending) {}
    var subject = db.query("""
        SELECT q.order_id,f.user_id,f.appealed_at IS NOT NULL AND f.reviewed_at IS NULL
        FROM order_fault f JOIN order_dispute q ON f.dispute_id=q.id
        WHERE f.dispute_id=? AND f.revoked_at IS NULL FOR UPDATE OF f
        """, (rs,n) -> new Subject(rs.getLong(1),rs.getObject(2,Long.class),rs.getBoolean(3)), id)
        .stream().findFirst().orElseThrow(ApiException::missing);
    if (subject.user() != null) orders.lockUser(subject.user());
    if (subject.pending()) {
      db.update("UPDATE order_fault SET appeal_result=?,reviewed_by=?,reviewed_at=now() WHERE dispute_id=?",
          body.note().strip(), admin.id(), id);
    } else if (action == Action.UPHOLD) throw ApiException.bad("Không có khiếu nại cần xử lý");
    if (action == Action.REVOKE) {
      db.update("UPDATE order_fault SET revoked_at=now(),revoked_by=?,revoke_note=? WHERE dispute_id=?",
          admin.id(), body.note().strip(), id);
    }
    if (subject.user() != null) FaultPolicy.notifyUser(db, subject.order(), subject.user(),
        action == Action.REVOKE ? "FAULT_REVOKED" : "FAULT_UPHELD");
  }
}
