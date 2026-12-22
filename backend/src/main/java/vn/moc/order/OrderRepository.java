package vn.moc.order;

import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import vn.moc.common.ApiException;
import vn.moc.delivery.CodHandoverService;

@Repository
public class OrderRepository {
  private final JdbcTemplate db;

  public OrderRepository(JdbcTemplate db) {
    this.db = db;
  }

  private static final String ORDER_SELECT = """
      SELECT o.*, p.method, p.status AS payment_status, p.bank_name, p.account_number, p.account_name,
        p.transfer_content, p.reported_at, p.paid_at, p.transaction_ref, d.redelivery_date,
        d.status AS delivery_status, dispute.kind AS dispute_status,
        EXISTS (SELECT 1 FROM order_delivery_event e WHERE e.order_id=o.id AND e.action='SHIPPER_REASSIGNED')
          AS delivery_reassigned,
        COALESCE(o.cancellation_reason, CASE WHEN o.status='CANCELLED' AND d.failure_kind='CUSTOMER_UNREACHABLE'
          THEN d.failure_kind END) AS resolved_cancellation_reason,
        CASE WHEN o.stock_return_pending THEN 'RETURN_IN_TRANSIT'
             WHEN o.stock_returned_at IS NOT NULL THEN 'RETURN_RECEIVED' END AS stock_return_status,
        CASE WHEN o.status<>'CANCELLED' THEN
          CASE WHEN v.last_error IS NOT NULL OR v.paid_amount-v.refunded_amount>v.amount
                 OR EXISTS (SELECT 1 FROM sepay_attempt a WHERE a.order_id=o.id AND a.requires_review)
                 THEN 'NEEDS_REVIEW'
               WHEN p.status='REPORTED'
                 OR EXISTS (SELECT 1 FROM sepay_va_webhook w WHERE w.order_id=o.id AND w.processed_at IS NULL)
                 THEN 'VERIFYING'
               WHEN v.paid_amount>0 AND v.paid_amount-v.refunded_amount<v.amount THEN 'PARTIAL'
          END
        END AS payment_review_status,
        CASE WHEN o.status='CANCELLED' AND p.method IN ('SEPAY','BANK_TRANSFER')
               AND (p.status='PAID' OR v.paid_amount>0) THEN
          CASE WHEN v.paid_amount>0 AND v.refunded_amount=v.paid_amount THEN 'REFUNDED'
               WHEN EXISTS (SELECT 1 FROM sepay_va_refund r WHERE r.order_id=o.id
                 AND r.status IN ('NEW','pending') AND r.next_check IS NOT NULL)
                 AND NOT EXISTS (SELECT 1 FROM sepay_va_refund r WHERE r.order_id=o.id
                   AND (r.status IN ('failed','rejected','REVIEW') OR
                     (r.status IN ('NEW','pending') AND r.queued_at<CURRENT_TIMESTAMP-INTERVAL '24 hours')))
                 THEN 'PENDING'
               ELSE 'REVIEW' END
        END AS delivery_refund_status, work.status AS action_status, cod.status AS cod_handover_status
      FROM shop_order o LEFT JOIN order_payment p ON p.order_id=o.id
      LEFT JOIN order_delivery d ON d.order_id=o.id
      LEFT JOIN sepay_va_order v ON v.order_id=o.id
      LEFT JOIN LATERAL (
        SELECT q.kind FROM order_dispute q WHERE q.order_id=o.id AND q.kind<>'DELIVERY_FAULT'
          AND q.state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND') ORDER BY q.id DESC LIMIT 1
      ) dispute ON TRUE
      CROSS JOIN LATERAL (SELECT CASE
        WHEN o.stock_return_pending THEN 'STOCK_RETURN'
        WHEN o.status IN ('CONFIRMED','SHIPPING') AND d.status='FAILED' THEN 'REASSIGNMENT'
        WHEN EXISTS (SELECT 1 FROM order_dispute q WHERE q.order_id=o.id
          AND q.state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND')) THEN 'DISPUTE_REVIEW'
        WHEN o.status='PENDING' AND (p.method='COD' OR p.status IN ('REPORTED', 'PAID'))
          THEN 'STORE_PROCESSING'
        WHEN o.status='DELIVERED' AND EXISTS (SELECT 1 FROM order_exchange x
          WHERE x.order_id=o.id AND x.status='APPROVED'
            AND x.return_inspected_at IS NOT NULL AND x.replacement_shipper_id IS NULL)
          THEN 'REPLACEMENT_ASSIGNMENT'
        WHEN o.status='DELIVERED' AND EXISTS (SELECT 1 FROM order_exchange x
          WHERE x.order_id=o.id AND x.status='APPROVED'
            AND x.return_picked_up_at IS NULL AND x.return_shipper_id IS NULL)
          THEN 'PICKUP_ASSIGNMENT'
        END AS status) work
      CROSS JOIN LATERAL (SELECT %s AS status) cod
      """.formatted(CodHandoverService.STATUS_SQL);

  private static final RowMapper<OrderView> ORDER_ROW = (row, n) -> {
    String method = row.getString("method");
    var payment = method == null ? null : new PaymentView(method, row.getString("payment_status"),
        row.getString("bank_name"), row.getString("account_number"), row.getString("account_name"),
        row.getString("transfer_content"), row.getObject("reported_at", java.time.OffsetDateTime.class),
        row.getObject("paid_at", java.time.OffsetDateTime.class), row.getString("transaction_ref"));
    String actionStatus = row.getString("action_status");
    String codStatus = row.getString("cod_handover_status");
    return new OrderView(row.getLong("id"), row.getString("recipient"), row.getString("phone"),
        row.getString("address"), row.getLong("total"), row.getString("status"),
        row.getObject("created_at", java.time.OffsetDateTime.class), List.of(), payment,
        row.getObject("customer_received_at", java.time.OffsetDateTime.class),
        row.getObject("receive_deadline", java.time.OffsetDateTime.class), row.getBoolean("received_automatically"),
        row.getObject("payment_expires_at", java.time.OffsetDateTime.class),
        row.getObject("redelivery_date", java.time.LocalDate.class), row.getBoolean("delivery_reassigned"),
        row.getString("resolved_cancellation_reason"), row.getString("delivery_refund_status"),
        actionStatus == null ? null : OrderView.ActionStatus.valueOf(actionStatus),
        codStatus == null ? null : CodHandoverService.Status.valueOf(codStatus),
        row.getString("stock_return_status"), row.getString("payment_review_status"),
        row.getString("delivery_status"), row.getString("dispute_status"));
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

  @org.springframework.transaction.annotation.Transactional
  public void claimGuest(long id, long user, String tokenHash) {
    int claimed = db.update("UPDATE shop_order SET user_id=? WHERE id=? AND user_id IS NULL AND guest_token_hash=?",
        user, id, tokenHash);
    if (claimed == 1) {
      lockUser(user);
      db.update("UPDATE order_dispute SET subject_id=? WHERE order_id=? AND fault_role='CUSTOMER' AND subject_id IS NULL", user, id);
      int linked = db.update("""
          UPDATE order_fault f SET user_id=? FROM order_dispute q
          WHERE f.dispute_id=q.id AND q.order_id=? AND f.role='CUSTOMER' AND f.user_id IS NULL
          """, user, id);
      if (linked > 0) FaultPolicy.warnIfNeeded(db, id, user, "CUSTOMER");
    }
    if (claimed == 0 && !Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM shop_order WHERE id=? AND user_id=? AND guest_token_hash IS NOT NULL)
        """, Boolean.class, id, user))) throw ApiException.missing();
  }

  public List<OrderView> list(Long owner, Long before, int limit, boolean issues) {
    return list(owner, before, limit, issues, new OrderFilters(null, null, null, null, null, null, null));
  }

  public List<OrderView> list(Long owner, Long before, int limit, boolean issues, OrderFilters filters) {
    return list(owner, before, limit, issues, filters, null);
  }

  public List<OrderView> list(Long owner, Long before, int limit, boolean issues, OrderFilters filters,
      OrderView.ActionStatus actionStatus) {
    var query = new StringBuilder(ORDER_SELECT).append(" WHERE TRUE");
    var args = new ArrayList<Object>();
    if (owner != null) {
      query.append(" AND o.user_id=?");
      args.add(owner);
    }
    if (issues) {
      query.append("""
           AND (work.status IN ('REPLACEMENT_ASSIGNMENT','PICKUP_ASSIGNMENT','STOCK_RETURN','DISPUTE_REVIEW')
             OR cod.status IN ('PENDING','SUBMITTED','DISCREPANCY') OR (d.status='FAILED' AND (o.status<>'CANCELLED'
               OR (p.method IN ('SEPAY','BANK_TRANSFER') AND p.status='PAID'
                 AND (v.order_id IS NULL OR v.refunded_amount<v.paid_amount))))
             OR EXISTS(SELECT 1 FROM sepay_attempt a WHERE a.order_id=o.id AND a.requires_review)
             OR EXISTS(SELECT 1 FROM sepay_va_order v WHERE v.order_id=o.id AND
                ((o.status<>'CANCELLED' AND v.last_error IS NOT NULL) OR (o.status<>'CANCELLED' AND v.paid_amount>0
                    AND v.paid_amount-v.refunded_amount<>v.amount)
                 OR (o.status='CANCELLED' AND v.paid_amount>v.refunded_amount)))
             OR (o.status='CANCELLED' AND EXISTS(
               SELECT 1 FROM sepay_receipt r JOIN sepay_attempt a ON a.invoice=r.invoice
               WHERE a.order_id=o.id AND r.refunded_at IS NULL)))
          """);
    }
    if (actionStatus != null) {
      switch (actionStatus) {
        case COD_TRANSFERRING -> query.append(" AND cod.status IN ('PENDING','DISCREPANCY')");
        case COD_AWAITING_RECONCILIATION -> query.append(" AND cod.status='SUBMITTED'");
        case PAYMENT_DISPUTE -> query.append(" AND dispute.kind='PAYMENT'");
        case DISPUTE_REVIEW -> query.append("""
             AND EXISTS (SELECT 1 FROM order_dispute q WHERE q.order_id=o.id
               AND q.state IN ('OPEN','BANK_DETAILS','MANUAL_REFUND'))
            """);
        default -> {
          query.append(" AND work.status=?");
          args.add(actionStatus.name());
        }
      }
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
        o.redeliveryDate(), o.deliveryReassigned(), o.cancellationReason(), o.refundStatus(), o.actionStatus(),
        o.codHandoverStatus(), o.stockReturnStatus(), o.paymentReviewStatus(),
        o.deliveryStatus(), o.disputeStatus())).toList();
  }

  public Map<Long, List<OrderView.Item>> itemsByOrder(List<Long> orderIds) {
    if (orderIds.isEmpty()) return Map.of();
    var items = new HashMap<Long, List<OrderView.Item>>();
    var ids = orderIds.toArray();
    String placeholders = String.join(",", Collections.nCopies(ids.length, "?"));
    db.query("""
        SELECT i.order_id,i.product_id,i.product_name,i.unit_price,i.quantity,p.sku,p.image_url,i.returned_good
        FROM order_item i LEFT JOIN product p ON p.id=i.product_id WHERE i.order_id IN (
        """ + placeholders + ") ORDER BY i.order_id,i.id", row -> {
      items.computeIfAbsent(row.getLong("order_id"), ignored -> new ArrayList<>())
          .add(new OrderView.Item(row.getLong("product_id"), row.getString("product_name"),
              row.getLong("unit_price"), row.getInt("quantity"), row.getString("sku"), row.getString("image_url"),
              row.getObject("returned_good",Integer.class)));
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
