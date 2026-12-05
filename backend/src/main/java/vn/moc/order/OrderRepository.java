package vn.moc.order;

import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import vn.moc.common.ApiException;

@Repository
public class OrderRepository {
  private final JdbcTemplate db;

  public OrderRepository(JdbcTemplate db) {
    this.db = db;
  }

  private static final String ORDER_SELECT = """
      SELECT o.*, p.method, p.status AS payment_status, p.bank_name, p.account_number, p.account_name,
        p.transfer_content, p.reported_at, p.paid_at, p.transaction_ref, d.redelivery_date,
        EXISTS (SELECT 1 FROM order_delivery_event e WHERE e.order_id=o.id AND e.action='SHIPPER_REASSIGNED')
          AS delivery_reassigned,
        CASE WHEN o.status='CANCELLED' AND d.failure_kind='CUSTOMER_UNREACHABLE'
          THEN d.failure_kind END AS cancellation_reason,
        CASE WHEN o.status='CANCELLED' AND d.failure_kind='CUSTOMER_UNREACHABLE'
               AND p.method IN ('SEPAY','BANK_TRANSFER') AND p.status='PAID' THEN
          CASE WHEN v.paid_amount>0 AND v.refunded_amount=v.paid_amount THEN 'REFUNDED'
               WHEN EXISTS (SELECT 1 FROM sepay_va_refund r WHERE r.order_id=o.id
                 AND r.status IN ('NEW','pending') AND r.next_check IS NOT NULL) THEN 'PENDING'
               ELSE 'REVIEW' END
        END AS delivery_refund_status
      FROM shop_order o LEFT JOIN order_payment p ON p.order_id=o.id
      LEFT JOIN order_delivery d ON d.order_id=o.id
      LEFT JOIN sepay_va_order v ON v.order_id=o.id
      """;

  private static final RowMapper<OrderView> ORDER_ROW = (row, n) -> {
    String method = row.getString("method");
    var payment = method == null ? null : new PaymentView(method, row.getString("payment_status"),
        row.getString("bank_name"), row.getString("account_number"), row.getString("account_name"),
        row.getString("transfer_content"), row.getObject("reported_at", java.time.OffsetDateTime.class),
        row.getObject("paid_at", java.time.OffsetDateTime.class), row.getString("transaction_ref"));
    return new OrderView(row.getLong("id"), row.getString("recipient"), row.getString("phone"),
        row.getString("address"), row.getLong("total"), row.getString("status"),
        row.getObject("created_at", java.time.OffsetDateTime.class), List.of(), payment,
        row.getObject("customer_received_at", java.time.OffsetDateTime.class),
        row.getObject("receive_deadline", java.time.OffsetDateTime.class), row.getBoolean("received_automatically"),
        row.getObject("payment_expires_at", java.time.OffsetDateTime.class),
        row.getObject("redelivery_date", java.time.LocalDate.class), row.getBoolean("delivery_reassigned"),
        row.getString("cancellation_reason"), row.getString("delivery_refund_status"));
  };

  public void lockUser(long user) {
    db.queryForObject("SELECT id FROM app_user WHERE id=? FOR UPDATE", Long.class, user);
  }

  public Optional<Long> prior(long user, String key) {
    return db
        .query(
            "SELECT id FROM shop_order WHERE user_id=? AND request_key=? AND guest_token_hash IS NULL",
            (r, n) -> r.getLong(1),
            user,
            key)
        .stream()
        .findFirst();
  }

  public Optional<Long> priorGuest(String tokenHash, String key) {
    return db.query("SELECT id FROM shop_order WHERE guest_token_hash=? AND request_key=?",
        (row, n) -> row.getLong(1), tokenHash, key).stream().findFirst();
  }

  public void lockGuestRequest(String tokenHash) {
    db.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", row -> {}, tokenHash);
  }

  public long create(Long user, String guestTokenHash, OrderInput p, long total) {
    var keys = new GeneratedKeyHolder();
    db.update(
        c -> {
          var s =
              c.prepareStatement(
                  "INSERT INTO shop_order(user_id,request_key,recipient,phone,address,total,guest_token_hash)"
                      + " VALUES(?,?,?,?,?,?,?)",
                  new String[] {"id"});
          s.setObject(1, user, java.sql.Types.BIGINT);
          s.setString(2, p.requestKey().toString());
          s.setString(3, p.recipient());
          s.setString(4, p.phone());
          s.setString(5, p.address());
          s.setLong(6, total);
          s.setString(7, guestTokenHash);
          return s;
        },
        keys);
    return Objects.requireNonNull(keys.getKey()).longValue();
  }

  public void line(long order, long product, String name, long price, int qty) {
    db.update(
        "INSERT INTO order_item(order_id,product_id,product_name,unit_price,quantity)"
            + " VALUES(?,?,?,?,?)",
        order,
        product,
        name,
        price,
        qty);
  }

  public OrderView get(long id, Long owner) {
    return find(owner == null ? "" : " AND o.user_id=?", owner == null ? new Object[] {id} : new Object[] {id, owner});
  }

  public OrderView getGuest(long id, String tokenHash) {
    return find(" AND o.user_id IS NULL AND o.guest_token_hash=?", new Object[] {id, tokenHash});
  }

  public List<OrderView> listGuest(Map<Long, String> proofs, Long before, int limit, OrderFilters filters) {
    if (proofs.isEmpty()) return List.of();
    var pairs = String.join(",", Collections.nCopies(proofs.size(), "(?,?)"));
    var query = new StringBuilder(ORDER_SELECT)
        .append(" WHERE o.user_id IS NULL AND (o.id, o.guest_token_hash) IN (").append(pairs).append(")");
    var args = new ArrayList<Object>();
    proofs.forEach((id, hash) -> { args.add(id); args.add(hash); });
    filters.appendTo(query, args);
    filters.appendPage(query, args, before, limit);
    return withItems(db.query(query.toString(), ORDER_ROW, args.toArray()));
  }

  private OrderView find(String ownership, Object[] args) {
    var order = db.query(ORDER_SELECT + " WHERE o.id=?" + ownership, ORDER_ROW, args)
        .stream().findFirst().orElseThrow(ApiException::missing);
    return withItems(List.of(order)).get(0);
  }

  public void claimGuest(long id, long user, String tokenHash) {
    int claimed = db.update("UPDATE shop_order SET user_id=? WHERE id=? AND user_id IS NULL AND guest_token_hash=?",
        user, id, tokenHash);
    if (claimed == 0 && !Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM shop_order WHERE id=? AND user_id=? AND guest_token_hash IS NOT NULL)
        """, Boolean.class, id, user))) throw ApiException.missing();
  }

  public List<OrderView> list(Long owner, Long before, int limit, boolean issues) {
    return list(owner, before, limit, issues, new OrderFilters(null, null, null, null, null, null, null));
  }

  public List<OrderView> list(Long owner, Long before, int limit, boolean issues, OrderFilters filters) {
    var query = new StringBuilder(ORDER_SELECT).append(" WHERE TRUE");
    var args = new ArrayList<Object>();
    if (owner != null) {
      query.append(" AND o.user_id=?");
      args.add(owner);
    }
    if (issues) {
      query.append("""
           AND ((d.status='FAILED' AND (o.status<>'CANCELLED'
               OR (p.method IN ('SEPAY','BANK_TRANSFER') AND p.status='PAID'
                 AND (v.order_id IS NULL OR v.refunded_amount<v.paid_amount))))
             OR EXISTS(SELECT 1 FROM sepay_attempt a WHERE a.order_id=o.id AND a.requires_review)
             OR EXISTS(SELECT 1 FROM sepay_va_order v WHERE v.order_id=o.id AND
               (v.last_error IS NOT NULL OR (v.paid_amount>0 AND v.paid_amount<v.amount)
                 OR (o.status='CANCELLED' AND v.paid_amount>v.refunded_amount)))
             OR (o.status='CANCELLED' AND EXISTS(
               SELECT 1 FROM sepay_receipt r JOIN sepay_attempt a ON a.invoice=r.invoice
               WHERE a.order_id=o.id AND r.refunded_at IS NULL)))
          """);
    }
    filters.appendTo(query, args);
    filters.appendPage(query, args, before, limit);
    return withItems(db.query(query.toString(), ORDER_ROW, args.toArray()));
  }

  private List<OrderView> withItems(List<OrderView> orders) {
    var items = itemsByOrder(orders.stream().map(OrderView::id).toList());
    return orders.stream().map(o -> new OrderView(o.id(), o.recipient(), o.phone(), o.address(), o.total(),
        o.status(), o.createdAt(), items.getOrDefault(o.id(), List.of()), o.payment(),
        o.customerReceivedAt(), o.receiveDeadline(), o.receivedAutomatically(), o.paymentExpiresAt(),
        o.redeliveryDate(), o.deliveryReassigned(), o.cancellationReason(), o.refundStatus())).toList();
  }

  public Map<Long, List<OrderView.Item>> itemsByOrder(List<Long> orderIds) {
    if (orderIds.isEmpty()) return Map.of();
    var items = new HashMap<Long, List<OrderView.Item>>();
    var ids = orderIds.toArray();
    String placeholders = String.join(",", Collections.nCopies(ids.length, "?"));
    db.query("""
        SELECT i.order_id,i.product_id,i.product_name,i.unit_price,i.quantity,p.sku,p.image_url
        FROM order_item i LEFT JOIN product p ON p.id=i.product_id WHERE i.order_id IN (
        """ + placeholders + ") ORDER BY i.order_id,i.id", row -> {
      items.computeIfAbsent(row.getLong("order_id"), ignored -> new ArrayList<>())
          .add(new OrderView.Item(row.getLong("product_id"), row.getString("product_name"),
              row.getLong("unit_price"), row.getInt("quantity"), row.getString("sku"), row.getString("image_url")));
    }, ids);
    return items;
  }

  public void lockOrder(long id) {
    if (db.query("SELECT id FROM shop_order WHERE id=? FOR UPDATE", (r,n)->r.getLong(1), id).isEmpty())
      throw ApiException.missing();
  }

  public boolean transition(long id, String from, String to) {
    return db.update("UPDATE shop_order SET status=? WHERE id=? AND status=?", to, id, from) == 1;
  }
}
