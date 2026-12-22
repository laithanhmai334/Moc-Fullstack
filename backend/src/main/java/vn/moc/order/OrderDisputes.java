package vn.moc.order;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@Service
public class OrderDisputes {
  public enum Kind { PAYMENT, REFUND, NOT_RECEIVED, DELIVERY_FAULT }
  public enum Severity { MINOR, MAJOR, CRITICAL }
  public enum Cause { DELIVERY, PACKING, ADVICE, PROCESSING }
  enum Audience { CUSTOMER, EMPLOYEE, ADMIN }
  public record Scope(long orderId, CurrentUser user, String guestProof, Audience audience) {}
  public record Evidence(long id, String source, String note, boolean hasPhoto, OffsetDateTime createdAt) {}
  public record Case(long id, Kind kind, String state, String note, String decisionNote,
      OffsetDateTime createdAt, String bankName, String accountNumber, String accountName,
      Long refundDue, String faultRole, String subjectName, String incident, List<Evidence> evidence) {}
  private record Row(long id, Kind kind, String state, Long subject, String deliveryKey, String faultRole, String incident) {}
  private record Delivery(long shipper, String key) {}

  private final JdbcTemplate db;
  private final OrderRepository orders;
  private final OrderService orderService;
  private final OrderCancellationService cancellations;
  private final SepayVaStore va;

  OrderDisputes(JdbcTemplate db, OrderRepository orders, OrderService orderService,
      OrderCancellationService cancellations, SepayVaStore va) {
    this.db = db;
    this.orders = orders;
    this.orderService = orderService;
    this.cancellations = cancellations;
    this.va = va;
  }

  private OrderView authorize(Scope scope) {
    if (scope.audience() != Audience.CUSTOMER) return orders.get(scope.orderId(), null);
    return scope.guestProof() != null ? orders.getGuest(scope.orderId(), scope.guestProof())
        : orders.get(scope.orderId(), scope.user().id());
  }

  @Transactional(readOnly=true)
  public List<Case> list(Scope scope) {
    authorize(scope);
    return db.query("""
        SELECT q.id,q.kind,q.state,q.note,q.decision_note,q.created_at,q.bank_name,q.account_number,q.account_name,
          q.incident,q.fault_role,u.name AS subject_name
        FROM order_dispute q LEFT JOIN app_user u ON u.id=q.subject_id WHERE q.order_id=?
          AND (q.kind<>'DELIVERY_FAULT' OR ? OR (? AND q.state='OPEN')) ORDER BY q.id DESC
        """, (rs, index) -> {
          long id = rs.getLong("id");
          var kind = Kind.valueOf(rs.getString("kind"));
          boolean showBank = scope.audience() == Audience.ADMIN && kind == Kind.REFUND;
          String state = rs.getString("state");
          return new Case(id, kind, state, rs.getString("note"), rs.getString("decision_note"),
              rs.getObject("created_at", OffsetDateTime.class),
              showBank ? rs.getString("bank_name") : null,
              showBank ? rs.getString("account_number") : null,
              showBank ? rs.getString("account_name") : null,
              showBank && "MANUAL_REFUND".equals(state) ? outstanding(scope.orderId()) : null,
              scope.audience() != Audience.CUSTOMER ? rs.getString("fault_role") : null,
              scope.audience() != Audience.CUSTOMER ? rs.getString("subject_name") : null,
              scope.audience() == Audience.CUSTOMER ? null : rs.getString("incident"),
              db.query("""
                  SELECT id,source,note,content IS NOT NULL AS has_photo,created_at
                  FROM order_dispute_evidence WHERE dispute_id=? AND (? OR source IN ('CUSTOMER','DECISION'))
                  ORDER BY id
                  """, (e, n) -> new Evidence(e.getLong("id"), e.getString("source"), e.getString("note"),
                       e.getBoolean("has_photo"), e.getObject("created_at", OffsetDateTime.class)),
                  id, scope.audience() != Audience.CUSTOMER));
        }, scope.orderId(), scope.audience() == Audience.ADMIN, scope.audience() == Audience.EMPLOYEE);
  }

  @Transactional
  public void open(Scope scope, Kind kind, String note, byte[] photo) {
    long orderId = scope.orderId();
    orders.lockOrder(orderId);
    var order = authorize(scope);
    if (kind == Kind.DELIVERY_FAULT) throw ApiException.bad("Loại yêu cầu không hợp lệ");
    Delivery delivery = null;
    switch (kind) {
      case PAYMENT -> {
        if (!"PENDING".equals(order.status()) || !sepay(order) || "PAID".equals(order.payment().status()))
          throw ApiException.bad("Đơn không còn chờ thanh toán SePay");
        if (photo == null || photo.length == 0)
          throw ApiException.bad("Vui lòng đính kèm ảnh bằng chứng khi báo thanh toán lỗi");
      }
      case REFUND -> {
        if (!"CANCELLED".equals(order.status()) || !sepay(order) || order.refundStatus() == null)
          throw ApiException.bad("Đơn chưa có khoản hoàn qua SePay");
      }
      case NOT_RECEIVED -> {
        if (!"DELIVERED".equals(order.status())
            || (order.customerReceivedAt() != null && !order.receivedAutomatically()))
          throw ApiException.bad("Đơn chưa giao hoặc bạn đã xác nhận nhận hàng");
        delivery = db.query("""
            SELECT shipper_id,completion_key FROM order_delivery WHERE order_id=? AND status='DELIVERED'
            """, (rs, n) -> new Delivery(rs.getLong(1), rs.getString(2)), orderId)
            .stream().findFirst().orElseThrow(() -> ApiException.bad("Đơn chưa có lần giao của shipper để đối chiếu"));
      }
      default -> throw ApiException.bad("Loại yêu cầu không hợp lệ");
    }
    var ids = db.query("""
        INSERT INTO order_dispute(order_id,kind,note,subject_id,delivery_key)
        VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING RETURNING id
        """, (rs, n) -> rs.getLong(1), orderId, kind.name(), note,
        delivery == null ? null : delivery.shipper(), delivery == null ? null : delivery.key());
    if (ids.isEmpty()) return;
    long id = ids.get(0);
    addEvidence(id, scope, "CUSTOMER", note, photo);
    if (delivery != null) {
      db.update("""
          INSERT INTO order_dispute_evidence(dispute_id,source,note,content)
          SELECT ?,'DELIVERY','Ảnh xác nhận của lần giao',content FROM order_delivery_photo WHERE order_id=?
          """, id, orderId);
    }
  }

  @Transactional
  public void staffEvidence(Scope scope, long id, String note, byte[] photo) {
    orders.lockOrder(scope.orderId());
    var row = find(scope, id);
    if (!"OPEN".equals(row.state())) throw ApiException.bad("Yêu cầu đã được xử lý");
    addEvidence(id, scope, "STAFF", note, photo);
  }

  @Transactional
  public void employeeFault(Scope scope, long employee, Cause cause, String note, byte[] photo) {
    long orderId = scope.orderId();
    orders.lockOrder(orderId);
    var order = authorize(scope);
    if (!exists("SELECT EXISTS(SELECT 1 FROM app_user WHERE id=? AND role='EMPLOYEE')", employee))
      throw ApiException.bad("Mã tài khoản nhân viên không hợp lệ");
    String incident;
    if (cause == Cause.DELIVERY) {
      incident = db.query("""
          SELECT 'delivery-' || e.id FROM order_delivery_event e JOIN order_delivery d ON d.order_id=e.order_id
          WHERE e.order_id=? AND d.status='FAILED' AND e.action IN
            ('FAILED','SHIPPER_UNABLE','SHIPPER_ACCIDENT','CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED',
             'NOT_RECEIVED','SHIPPER_PICKUP_UNABLE')
          ORDER BY e.id DESC LIMIT 1
          """, (rs,n) -> rs.getString(1), orderId).stream().findFirst()
          .orElseThrow(() -> ApiException.bad("Không có lần giao thất bại để đối chiếu"));
      if (exists("""
          SELECT EXISTS(SELECT 1 FROM order_delivery_event WHERE 'delivery-' || id=?
            AND action IN ('SHIPPER_ACCIDENT','NOT_RECEIVED'))
          """, incident)) throw ApiException.bad("Tai nạn hoặc lần giao đã xử lý không được quy lỗi thêm");
    } else {
      incident = cause.name() + "-" + order.id();
    }
    if (exists("SELECT EXISTS(SELECT 1 FROM order_fault WHERE incident=? AND revoked_at IS NULL)", incident))
      throw ApiException.bad("Sự cố này đã được xác định trách nhiệm");
    if (exists("SELECT EXISTS(SELECT 1 FROM order_dispute WHERE incident=? AND subject_id=? AND state='OPEN')",
        incident, employee)) throw ApiException.bad("Nhân viên đã có báo cáo đang chờ cho sự cố này");
    long id = db.queryForObject("""
        INSERT INTO order_dispute(order_id,kind,note,subject_id,fault_role,incident)
        VALUES(?,'DELIVERY_FAULT',?,?,'EMPLOYEE',?) RETURNING id
        """, Long.class, orderId, note, employee, incident);
    addEvidence(id, scope, "STAFF", note, photo);
    db.update("INSERT INTO order_notification(order_id,audience,kind) VALUES(?,'ADMIN','FAULT_REPORT')", orderId);
  }

  @Transactional
  public void decide(Scope scope, long id, boolean approve, String note, byte[] photo) {
    decide(scope, id, approve, note, photo, Severity.MINOR);
  }

  @Transactional
  public void decide(Scope scope, long id, boolean approve, String note, byte[] photo, Severity severity) {
    long orderId = scope.orderId();
    orders.lockOrder(orderId);
    var row = find(scope, id);
    if (("cod24-" + orderId).equals(row.incident())) {
      vn.moc.delivery.CodLimits.reviewOverdue(db, orderId);
      row = find(scope, id);
    }
    if (("cod48-" + orderId).equals(row.incident())) severity = Severity.CRITICAL;
    var order = orders.get(orderId, null);
    if (!"OPEN".equals(row.state())) throw ApiException.bad("Yêu cầu đã được xử lý");
    String next = approve ? "APPROVED" : "REJECTED";
    if (approve) {
      switch (row.kind()) {
        case PAYMENT -> {
          if (!"PENDING".equals(order.status()) || !sepay(order))
            throw ApiException.bad("Đơn không còn chờ xác nhận");
          db.update("""
              UPDATE order_payment SET status='PAID', paid_at=CURRENT_TIMESTAMP, confirmed_by=?
              WHERE order_id=? AND method='SEPAY' AND status='UNPAID'
              """, scope.user().id(), orderId);
          orderService.advance(orderId, "CONFIRMED", true, scope.user().id());
        }
        case REFUND -> {
          if (outstanding(orderId) <= 0)
            throw ApiException.bad("Chưa có khoản hoàn thủ công khả dụng. Kiểm tra kết quả hoàn tự động.");
          next = "BANK_DETAILS";
        }
        case NOT_RECEIVED -> {
          reopenDelivery(order, row, scope.user().id());
          recordFault(orderId, row, scope.user().id(), "SHIPPER", severity);
        }
        case DELIVERY_FAULT -> {
          recordFault(orderId, row, scope.user().id(), row.faultRole(), severity);
          if ("CUSTOMER".equals(row.faultRole())) cancellations.cancelUnreachableDelivery(orderId, scope.user().id());
        }
      }
    } else {
      if ((row.kind() == Kind.REFUND || row.kind() == Kind.NOT_RECEIVED) && photo == null)
        throw ApiException.bad("Cần ảnh bằng chứng khi từ chối");
      if (row.kind() == Kind.PAYMENT) cancellations.rejectPaymentReport(orderId, scope.user().id(), note);
    }
    addEvidence(id, scope, "DECISION", note, photo);
    db.update("UPDATE order_dispute SET state=?,decision_note=?,decided_by=? WHERE id=?",
        next, note, scope.user().id(), id);
  }

  @Transactional
  public void bankDetails(Scope scope, long id, String bank, String number, String name) {
    orders.lockOrder(scope.orderId());
    var row = find(scope, id);
    if (row.kind() != Kind.REFUND || !"BANK_DETAILS".equals(row.state()))
      throw ApiException.bad("Yêu cầu chưa được duyệt bổ sung tài khoản");
    db.update("""
        UPDATE order_dispute SET state='MANUAL_REFUND',bank_name=?,account_number=?,account_name=? WHERE id=?
        """, bank, number, name, id);
  }

  @Transactional
  public void completeRefund(Scope scope, long id, long amount, String reference, String note, byte[] photo) {
    orders.lockOrder(scope.orderId());
    var row = find(scope, id);
    if (row.kind() != Kind.REFUND || !"MANUAL_REFUND".equals(row.state()) || photo == null)
      throw ApiException.bad("Cần tài khoản đã bổ sung và ảnh bill hoàn tiền");
    va.recordExternalRefund(scope.orderId(), scope.user().id(), amount, reference.toUpperCase(Locale.ROOT), note, true);
    addEvidence(id, scope, "DECISION", note, photo);
    db.update("""
        UPDATE order_dispute SET state='REFUNDED',decision_note=?,decided_by=?,
          bank_name=NULL,account_number=NULL,account_name=NULL WHERE id=?
        """, note, scope.user().id(), id);
  }

  byte[] photo(Scope scope, long id, long evidence) {
    find(scope, id);
    return db.query("""
        SELECT content FROM order_dispute_evidence WHERE id=? AND dispute_id=? AND content IS NOT NULL
          AND (? OR source IN ('CUSTOMER','DECISION'))
        """, (rs, n) -> rs.getBytes(1), evidence, id, scope.audience() != Audience.CUSTOMER)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  private Row find(Scope scope, long id) {
    authorize(scope);
    return db.query("""
        SELECT id,kind,state,subject_id,delivery_key,fault_role,incident FROM order_dispute
        WHERE id=? AND order_id=? AND (kind<>'DELIVERY_FAULT' OR ? OR (? AND state='OPEN'))
        """, (rs, n) -> new Row(rs.getLong("id"), Kind.valueOf(rs.getString("kind")), rs.getString("state"),
            rs.getObject("subject_id", Long.class), rs.getString("delivery_key"), rs.getString("fault_role"), rs.getString("incident")),
        id, scope.orderId(), scope.audience() == Audience.ADMIN, scope.audience() == Audience.EMPLOYEE)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  private long outstanding(long id) {
    return db.query("""
        SELECT %s FROM sepay_va_order v JOIN shop_order o ON o.id=v.order_id WHERE o.id=?
        """.formatted(SepayVaStore.EXTERNAL_REFUND_DUE), (rs, n) -> rs.getLong(1), id)
        .stream().findFirst().orElse(0L);
  }

  private void addEvidence(long id, Scope scope, String source, String note, byte[] photo) {
    db.update("INSERT INTO order_dispute_evidence(dispute_id,actor_id,source,note,content) VALUES(?,?,?,?,?)",
        id, scope.user() == null ? null : scope.user().id(), source, note, photo);
  }

  private void recordFault(long orderId, Row row, long admin, String role, Severity severity) {
    if (row.subject() != null) orders.lockUser(row.subject());
    if (row.incident() != null) {
      if (exists("SELECT EXISTS(SELECT 1 FROM order_fault WHERE incident=? AND revoked_at IS NULL)", row.incident()))
        throw ApiException.bad("Sự cố đã có người chịu trách nhiệm");
      db.update("""
          UPDATE order_dispute SET state='REJECTED',decided_by=?,
            decision_note='Đã xác định người chịu trách nhiệm khác cho cùng sự cố'
          WHERE order_id=? AND incident=? AND id<>? AND state='OPEN'
          """, admin, orderId, row.incident(), row.id());
    }
    db.update("""
        INSERT INTO order_fault(dispute_id,user_id,role,recorded_by,severity,incident)
        VALUES(?,?,?,?,?,?)
        """, row.id(), row.subject(), role, admin, severity.name(), row.incident());
    if (row.subject() != null) {
      FaultPolicy.warnIfNeeded(db, orderId, row.subject(), role);
    }
  }

  private void reopenDelivery(OrderView order, Row row, long admin) {
    long id = order.id();
    if (!"DELIVERED".equals(order.status()) || (order.customerReceivedAt() != null && !order.receivedAutomatically()))
      throw ApiException.bad("Đơn không còn đủ điều kiện giao lại");
    if (order.codHandoverStatus() != null
        && !List.of("RECEIVED", "ADJUSTED").contains(order.codHandoverStatus().name()))
      throw ApiException.bad("Cần hoàn tất đối soát COD của lần giao trước");
    if (exists("SELECT EXISTS(SELECT 1 FROM order_exchange WHERE order_id=? AND status IN ('REQUESTED','APPROVED','COMPLETED'))", id))
      throw ApiException.bad("Đơn có yêu cầu đổi hàng cần được xử lý trước");
    db.queryForObject("SELECT id FROM app_user WHERE id=? FOR NO KEY UPDATE", Long.class, row.subject());
    if (db.update("""
        UPDATE order_delivery SET custody='WITH_SHIPPER',status='FAILED',completed_at=NULL,completion_key=NULL,started_at=NULL,
          cod_collected=0,failed_at=CURRENT_TIMESTAMP,failure_kind=NULL,failure_reason='Khách chưa nhận hàng'
        WHERE order_id=? AND status='DELIVERED' AND completion_key=?
        """, id, row.deliveryKey()) != 1) throw ApiException.bad("Lần giao đã thay đổi");
    db.update("DELETE FROM order_delivery_photo WHERE order_id=?", id);
    db.update("""
        UPDATE shop_order SET status='CONFIRMED',delivered_at=NULL,customer_received_at=NULL,
          receive_deadline=NULL,received_automatically=FALSE WHERE id=?
        """, id);
    db.update("""
        INSERT INTO order_delivery_event(order_id,actor_id,action,note)
        VALUES (?,?,'NOT_RECEIVED','Shop duyệt giao lại')
        """, id, admin);
  }

  private boolean exists(String sql, Object... args) {
    return Boolean.TRUE.equals(db.queryForObject(sql, Boolean.class, args));
  }

  private boolean sepay(OrderView order) {
    return order.payment() != null && "SEPAY".equals(order.payment().method());
  }
}
