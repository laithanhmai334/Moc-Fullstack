package vn.moc.order;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@Service
public class OrderNotifications {
  public enum Category { ORDER, REVIEW, PAYROLL }
  public record Item(long id, Long orderId, Long exchangeId, String payrollMonth, Category category, String kind,
      OffsetDateTime createdAt, boolean read) {}
  public record Inbox(List<Item> items, long unread, Long nextBefore, Map<Category, Long> unreadByCategory) {}

  record Scope(long viewer, String condition, List<Object> args) {}

  private static final String VISIBLE = """
      FROM order_notification n LEFT JOIN shop_order o ON o.id=n.order_id
      LEFT JOIN order_notification_read r ON r.notification_id=n.id AND r.viewer_id=?
      WHERE
      """;

  private static final String OWNER_UPDATES = """
      n.audience='OWNER' AND n.category='ORDER' AND (
        n.kind IN ('ORDER_CONFIRMED', 'ORDER_SHIPPING', 'ORDER_DELIVERED',
          'DELIVERY_ASSIGNED', 'DELIVERY_FAILED', 'DELIVERY_RESCHEDULED', 'DELIVERY_ETA_CHANGED',
          'EXCHANGE_APPROVED', 'EXCHANGE_REJECTED', 'EXCHANGE_PICKUP_ASSIGNED',
          'EXCHANGE_PICKED_UP', 'EXCHANGE_INSPECTED', 'EXCHANGE_REPLACEMENT_ASSIGNED',
          'EXCHANGE_REPLACEMENT_RESCHEDULED', 'EXCHANGE_COMPLETED')
        OR (n.kind='ORDER_CANCELLED' AND EXISTS (
          SELECT 1 FROM order_delivery d WHERE d.order_id=n.order_id
            AND d.status='FAILED' AND d.failure_kind='CUSTOMER_UNREACHABLE'))
        OR (n.kind='PAYMENT_PAID' AND EXISTS (
          SELECT 1 FROM order_payment p WHERE p.order_id=n.order_id AND p.confirmed_by IS NOT NULL))
      )
      """;

  private final JdbcTemplate db;

  OrderNotifications(JdbcTemplate db) {
    this.db = db;
  }

  static Scope account(CurrentUser user) {
    Scope normal = switch (user.role()) {
      case "EMPLOYEE" -> new Scope(user.id(), "n.audience='ADMIN' AND n.kind NOT LIKE 'COD_LIMIT_%' AND n.kind NOT IN ('FAULT_APPEAL','FAULT_REPORT')", List.of());
      case "ADMIN" -> new Scope(user.id(), "n.audience='ADMIN'", List.of());
      case "SHIPPER" -> new Scope(user.id(), """
          n.audience='SHIPPER' AND n.shipper_id=? AND (
            (n.kind LIKE 'PARCEL_%' AND EXISTS (SELECT 1 FROM order_delivery d WHERE d.order_id=n.order_id
              AND (n.shipper_id=d.shipper_id OR n.shipper_id=d.successor)))
            OR ((n.kind='DELIVERY_ASSIGNED' OR n.kind LIKE 'COD_LIMIT_%') AND EXISTS (
              SELECT 1 FROM order_delivery d WHERE d.order_id=n.order_id AND d.shipper_id=n.shipper_id))
            OR (n.kind='EXCHANGE_PICKUP_ASSIGNED' AND EXISTS (
              SELECT 1 FROM order_exchange x WHERE x.id=n.exchange_id AND x.return_shipper_id=n.shipper_id))
            OR (n.kind IN ('EXCHANGE_REPLACEMENT_ASSIGNED', 'EXCHANGE_REPLACEMENT_RESCHEDULED') AND EXISTS (
              SELECT 1 FROM order_exchange x WHERE x.id=n.exchange_id AND x.replacement_shipper_id=n.shipper_id))
          )
          """, List.of(user.id()));
      case "CUSTOMER" -> new Scope(user.id(), OWNER_UPDATES + " AND o.user_id=?", List.of(user.id()));
      default -> throw ApiException.missing();
    };
    var args = new ArrayList<>(normal.args());
    args.add(user.id());
    String personal = switch (user.role()) {
      case "EMPLOYEE", "SHIPPER" -> "n.recipient_id=?";
      default -> "n.recipient_id=? AND n.category<>'PAYROLL'";
    };
    return new Scope(user.id(), "((" + normal.condition() + ") OR (" + personal + "))", args);
  }

  static Scope guest(Map<Long, String> proofs) {
    if (proofs.isEmpty()) return new Scope(0, "FALSE", List.of());
    var args = new ArrayList<Object>();
    proofs.forEach((id, hash) -> { args.add(id); args.add(hash); });
    String pairs = String.join(",", Collections.nCopies(proofs.size(), "(?,?)"));
    return new Scope(0, OWNER_UPDATES + " AND o.user_id IS NULL AND (o.id,o.guest_token_hash) IN (" + pairs + ")", args);
  }

  Inbox list(Scope scope, Long before, int limit, Category category) {
    OrderController.checkedLimit(before, limit);
    var args = new ArrayList<Object>();
    args.add(scope.viewer());
    args.addAll(scope.args());
    var unreadByCategory = new EnumMap<Category, Long>(Category.class);
    for (var value : Category.values()) unreadByCategory.put(value, 0L);
    db.query("SELECT n.category,count(*) " + VISIBLE + scope.condition()
        + " AND r.notification_id IS NULL GROUP BY n.category", row -> {
          unreadByCategory.put(Category.valueOf(row.getString(1)), row.getLong(2));
        }, args.toArray());
    long unread = unreadByCategory.values().stream().mapToLong(Long::longValue).sum();
    String categoryFilter = category == null ? "" : " AND n.category=?";
    if (category != null) args.add(category.name());
    String cursor = before == null ? "" : " AND n.id<?";
    if (before != null) args.add(before);
    args.add(limit + 1);
    var items = db.query("""
        SELECT n.id,n.order_id,n.exchange_id,to_char(n.payroll_period,'YYYY-MM') AS payroll_month,
          n.category,n.kind,n.created_at,r.notification_id IS NOT NULL AS read
        """ + VISIBLE + scope.condition() + categoryFilter + cursor + " ORDER BY n.id DESC LIMIT ?", (row, index) ->
        new Item(row.getLong("id"), row.getObject("order_id", Long.class), row.getObject("exchange_id", Long.class),
            row.getString("payroll_month"),
            Category.valueOf(row.getString("category")), row.getString("kind"),
            row.getObject("created_at", OffsetDateTime.class), row.getBoolean("read")), args.toArray());
    if (items.size() <= limit) return new Inbox(items, unread, null, unreadByCategory);
    return new Inbox(items.subList(0, limit), unread, items.get(limit - 1).id(), unreadByCategory);
  }

  void read(Scope scope, long id) {
    var args = new ArrayList<Object>();
    args.add(scope.viewer());
    args.addAll(scope.args());
    args.add(id);
    args.add(scope.viewer());
    boolean found = Boolean.TRUE.equals(db.queryForObject("""
        WITH visible AS (SELECT n.id
        """ + VISIBLE + scope.condition() + """
         AND n.id=?), marked AS (
          INSERT INTO order_notification_read(notification_id, viewer_id)
          SELECT id, ? FROM visible ON CONFLICT DO NOTHING
        )
        SELECT EXISTS(SELECT 1 FROM visible)
        """, Boolean.class, args.toArray()));
    if (!found) throw ApiException.missing();
  }

  void readAll(Scope scope) {
    var args = new ArrayList<Object>();
    args.add(scope.viewer());
    args.add(scope.viewer());
    args.addAll(scope.args());
    db.update("""
        INSERT INTO order_notification_read(notification_id, viewer_id)
        SELECT n.id, ?
        """ + VISIBLE + scope.condition() + " AND r.notification_id IS NULL ON CONFLICT DO NOTHING", args.toArray());
  }
}
