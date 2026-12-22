package vn.moc.delivery;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.OrderRepository;

@Service
public class CodHandoverService {
  private final JdbcTemplate db;
  private final OrderRepository orders;

  public CodHandoverService(JdbcTemplate db, OrderRepository orders) {
    this.db = db;
    this.orders = orders;
  }

  public enum Status { PENDING, SUBMITTED, DISCREPANCY, RECEIVED, ADJUSTED }

  public static final String STATUS_SQL = """
      CASE WHEN d.status='DELIVERED' AND o.status='DELIVERED' AND p.method='COD'
        AND p.status='PAID' AND d.cod_collected>0 THEN COALESCE(
          (SELECT e.status FROM cod_handover_event e WHERE e.order_id=o.id
            ORDER BY e.revision DESC LIMIT 1), 'PENDING')
      END
      """;

  public record Event(int revision, Status status, long amount, String note,
      long actorId, OffsetDateTime recordedAt) {}

  public record View(long expectedAmount, int revision, Status status, List<Event> history) {}

  public View read(long orderId, CurrentUser actor, boolean admin) {
    String role = admin ? "ADMIN" : "SHIPPER";
    var rows = db.query("""
        SELECT d.cod_collected
        FROM order_delivery d JOIN order_payment p ON p.order_id=d.order_id
        JOIN shop_order o ON o.id=d.order_id
        JOIN app_user a ON a.id=? AND a.role=? AND a.enabled
        WHERE d.order_id=? AND (a.role='ADMIN' OR d.shipper_id=a.id)
          AND d.status='DELIVERED' AND o.status='DELIVERED' AND p.method='COD'
          AND p.status='PAID' AND d.cod_collected>0
        """, (rs, row) -> rs.getLong(1), actor.id(), role, orderId);
    if (rows.isEmpty()) throw ApiException.missing();
    var history = db.query("""
        SELECT revision,status,amount,note,actor_id,recorded_at FROM cod_handover_event
        WHERE order_id=? ORDER BY revision DESC
        """, (rs, row) -> new Event(rs.getInt("revision"), Status.valueOf(rs.getString("status")),
        rs.getLong("amount"), rs.getString("note"), rs.getLong("actor_id"),
        rs.getObject("recorded_at", OffsetDateTime.class)), orderId);
    return history.isEmpty() ? new View(rows.get(0), 0, Status.PENDING, history)
        : new View(rows.get(0), history.get(0).revision(), history.get(0).status(), history);
  }

  @Transactional
  public View submit(long orderId, int revision, String note, CurrentUser actor) {
    orders.lockOrder(orderId);
    View before = read(orderId, actor, false);
    return record(orderId, before, revision, Status.SUBMITTED, before.expectedAmount(), note, actor);
  }

  @Transactional
  public View verify(long orderId, int revision, long amount, String note, CurrentUser actor) {
    orders.lockOrder(orderId);
    View before = read(orderId, actor, true);
    Status next = amount == before.expectedAmount() ? Status.RECEIVED : Status.DISCREPANCY;
    return record(orderId, before, revision, next, amount, note, actor);
  }

  @Transactional
  public View closeDiscrepancy(long orderId, int revision, String note, CurrentUser actor) {
    orders.lockOrder(orderId);
    View before = read(orderId, actor, true);
    long received = before.history().isEmpty() ? 0 : before.history().get(0).amount();
    return record(orderId, before, revision, Status.ADJUSTED, received, note, actor);
  }

  private View record(long orderId, View before, int revision, Status status, long amount,
      String note, CurrentUser actor) {
    String text = note == null ? "" : note.strip();
    if (before.revision() != revision) {
      if (!before.history().isEmpty()) {
        Event latest = before.history().get(0);
        if (latest.revision() - 1 == revision && latest.actorId() == actor.id()
            && latest.status() == status && latest.amount() == amount && latest.note().equals(text)) return before;
      }
      throw new ApiException(HttpStatus.CONFLICT, "Đối soát COD đã thay đổi. Vui lòng tải lại.");
    }
    boolean allowed = switch (status) {
      case SUBMITTED -> before.status() == Status.PENDING || before.status() == Status.DISCREPANCY;
      case ADJUSTED -> before.status() == Status.DISCREPANCY;
      default -> before.status() == Status.SUBMITTED;
    };
    if (!allowed) throw new ApiException(HttpStatus.CONFLICT, "Đơn chưa đến bước đối soát này.");
    if ((status == Status.DISCREPANCY || before.status() == Status.DISCREPANCY) && text.isBlank())
      throw ApiException.bad("Cần ghi rõ chênh lệch hoặc cách đã xử lý chênh lệch COD");
    db.queryForObject("""
        SELECT u.id FROM app_user u JOIN order_delivery d ON d.shipper_id=u.id
        WHERE d.order_id=? FOR NO KEY UPDATE OF u
        """, Long.class, orderId);
    CodLimits.reviewOverdue(db, orderId);
    db.update("""
        INSERT INTO cod_handover_event(order_id,revision,status,amount,note,actor_id)
        VALUES (?,?,?,?,?,?)
        """, orderId, revision + 1, status.name(), amount, text, actor.id());
    return read(orderId, actor, status != Status.SUBMITTED);
  }
}
