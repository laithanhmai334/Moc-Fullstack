package vn.moc.delivery;

import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.BankPaymentService;
import vn.moc.order.OrderRepository;
import vn.moc.order.SepayService;

@Service
public class DeliveryService {
  public enum FailureKind {
    SHIPPER_PICKUP_UNABLE, SHIPPER_UNABLE, SHIPPER_ACCIDENT, CUSTOMER_RESCHEDULED, CUSTOMER_UNREACHABLE, CUSTOMER_REFUSED
  }
  public record Failure(FailureKind kind, @Size(max=500) String reason,
      LocalDate redeliveryDate, OffsetDateTime assignedAt, OffsetDateTime startedAt) {}
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
  private final JdbcTemplate db;
  private final OrderRepository orders;
  private final BankPaymentService payments;
  private final SepayService sepay;
  private static final String VIEW_SQL = """
      SELECT o.id AS order_id,o.user_id,o.status AS order_status,o.recipient,o.phone,
        o.address,o.total,p.method,p.status AS payment_status,d.shipper_id,
        u.name AS shipper_name,d.status AS delivery_status,d.assigned_at,d.started_at,
        d.completed_at,d.failure_reason,d.failure_kind,d.redelivery_date,d.note,COALESCE(d.cod_collected,0) AS cod_collected,
        EXISTS(SELECT 1 FROM order_delivery_photo ph WHERE ph.order_id=o.id) AS has_photo, eta.eta_from, eta.promised_date, eta.revised_eta,
        d.custody,d.parcel_revision,d.released,d.accepted,d.explained,pc.due,pc.stage,cod.status AS cod_handover_status
      FROM shop_order o JOIN order_payment p ON p.order_id=o.id
      LEFT JOIN moc_delivery_dates eta ON eta.order_id=o.id
      LEFT JOIN order_delivery d ON d.order_id=o.id
      LEFT JOIN parcel_clock pc ON pc.order_id=d.order_id
      LEFT JOIN app_user u ON u.id=d.shipper_id
      CROSS JOIN LATERAL (SELECT %s AS status) cod
      """.formatted(CodHandoverService.STATUS_SQL);

  private final DeliveryPromiseService promises;
  private final ShipperAvailability availability;
  private final CodLimits codLimits;

  public ShipperAvailability.Options candidates(long id,String query) {
    var order = orders.get(id, null);
    return availability.options(availability.orderWindow(id),query,
        "COD".equals(order.payment().method()) && !"PAID".equals(order.payment().status()));
  }

  public DeliveryService(JdbcTemplate db, OrderRepository orders,
      BankPaymentService payments, SepayService sepay, DeliveryPromiseService promises, ShipperAvailability availability,
      CodLimits codLimits) {
    this.codLimits = codLimits;
    this.availability = availability;
    this.promises = promises;
    this.db = db;
    this.orders = orders;
    this.payments = payments;
    this.sepay = sepay;
  }

  void role(CurrentUser user, String required) {
    // Resolve current DB role as well, including callers outside HTTP controllers.
    if (user == null || !required.equals(user.role())
        || db.queryForObject("SELECT COUNT(*) FROM app_user WHERE id=? AND role=? AND enabled "
            + "AND (role='ADMIN' OR id IN (SELECT id FROM eligible_staff))",
            Integer.class, user.id(), required) != 1) {
      throw new ApiException(HttpStatus.FORBIDDEN, "Không có quyền thực hiện thao tác");
    }
  }

  private void staff(CurrentUser user) {
    role(user, user != null && "EMPLOYEE".equals(user.role()) ? "EMPLOYEE" : "ADMIN");
  }

  @Transactional
  public void promote(long userId, CurrentUser actor) {
    role(actor, "ADMIN");
    var users = db.queryForList("SELECT role,enabled FROM app_user WHERE id=? FOR UPDATE", userId);
    if (users.isEmpty()) throw ApiException.missing();
    String current = (String) users.get(0).get("role");
    if (Boolean.FALSE.equals(users.get(0).get("enabled"))) throw ApiException.bad("Cần mở khóa tài khoản trước khi cấp vai trò");
    if ("SHIPPER".equals(current)) return;
    if (!"CUSTOMER".equals(current)) throw ApiException.bad("Chỉ cấp vai trò Shipper cho tài khoản khách hàng");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE id=?", userId);
  }

  public List<Map<String,Object>> users(CurrentUser actor, String query, boolean shippersOnly) {
    staff(actor);
    String term = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    if (term.length() > 100) throw ApiException.bad("Từ khóa tối đa 100 ký tự");
    return db.queryForList("""
        SELECT id,name,email,role FROM app_user
        WHERE enabled AND role IN ('CUSTOMER','SHIPPER') AND (NOT ? OR role='SHIPPER')
          AND (POSITION(? IN LOWER(name))>0
          OR POSITION(? IN LOWER(email))>0) ORDER BY id DESC LIMIT 50
        """, shippersOnly, term, term);
  }

  public List<DeliveryView> list(CurrentUser actor, boolean admin, int page, boolean openCod) {
    if (admin) staff(actor);
    else role(actor, "SHIPPER");
    if (page < 0 || page > 100000) throw ApiException.bad("Trang không hợp lệ");
    String condition = admin
        ? " WHERE (o.status IN ('CONFIRMED','SHIPPING') OR d.order_id IS NOT NULL)"
        : " WHERE d.shipper_id=?";
    if (openCod) condition += " AND cod.status IN ('PENDING','SUBMITTED','DISCREPANCY')";
    Object[] args = admin ? new Object[] {page * 25} : new Object[] {actor.id(), page * 25};
    var deliveries = db.query(VIEW_SQL + condition + " ORDER BY o.id DESC LIMIT 25 OFFSET ?",
        (rs, n) -> map(rs, List.of()), args);
    if (admin) return deliveries;
    var items = orders.itemsByOrder(deliveries.stream().map(DeliveryView::orderId).toList());
    return deliveries.stream()
        .map(delivery -> delivery.withItems(items.getOrDefault(delivery.orderId(), List.of())))
        .toList();
  }

  public DeliveryView read(long id, CurrentUser actor) {
    var rows = db.queryForList(VIEW_SQL + " WHERE o.id=?", id);
    if (rows.isEmpty() || actor == null) throw ApiException.missing();
    var row = rows.get(0);
    String dbRole = db.queryForObject("SELECT CASE WHEN role IN ('EMPLOYEE','SHIPPER') AND id NOT IN (SELECT id FROM eligible_staff) THEN 'PENDING' ELSE role END FROM app_user WHERE id=?", String.class, actor.id());
    boolean admin = Set.of("ADMIN", "EMPLOYEE").contains(dbRole);
    boolean owner = row.get("user_id") instanceof Number userId && userId.longValue() == actor.id();
    boolean shipper = "SHIPPER".equals(dbRole) && row.get("shipper_id") != null
        && ((Number) row.get("shipper_id")).longValue() == actor.id();
    if (!admin && !owner && !shipper) throw ApiException.missing();
    return view(id);
  }

  public DeliveryView readDetail(long id, CurrentUser actor) {
    var delivery = read(id, actor);
    if (!"SHIPPER".equals(actor.role())) return delivery;
    return delivery.withItems(orders.itemsByOrder(List.of(id)).getOrDefault(id, List.of()));
  }

  DeliveryView view(long id) {
    var events = db.query("""
        SELECT action,note,created_at FROM order_delivery_event WHERE order_id=? ORDER BY id
        """, (rs, n) -> new DeliveryView.Event(rs.getString("action"), rs.getString("note"),
            rs.getObject("created_at", OffsetDateTime.class)), id);
    return db.query(VIEW_SQL + " WHERE o.id=?", (rs, n) -> map(rs, events), id)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  private DeliveryView map(java.sql.ResultSet rs, List<DeliveryView.Event> events)
      throws java.sql.SQLException {
    String kind = rs.getString("failure_kind");
    String codStatus = rs.getString("cod_handover_status");
    return new DeliveryView(rs.getLong("order_id"), rs.getString("order_status"),
        rs.getString("recipient"), rs.getString("phone"), rs.getString("address"),
        rs.getLong("total"), rs.getString("method"), rs.getString("payment_status"),
        rs.getObject("shipper_id", Long.class), rs.getString("shipper_name"),
        rs.getString("delivery_status"), rs.getObject("assigned_at", OffsetDateTime.class),
        rs.getObject("started_at", OffsetDateTime.class), rs.getObject("completed_at", OffsetDateTime.class),
        rs.getString("failure_reason"), rs.getString("note"), rs.getLong("cod_collected"),
        rs.getBoolean("has_photo"), events,
        rs.getObject("eta_from", java.time.LocalDate.class),
        rs.getObject("promised_date", java.time.LocalDate.class),
        rs.getObject("revised_eta", LocalDate.class),
        kind == null ? null : FailureKind.valueOf(kind), rs.getObject("redelivery_date", LocalDate.class), null,
        codStatus == null ? null : CodHandoverService.Status.valueOf(codStatus),
        rs.getString("custody"),rs.getLong("parcel_revision"),rs.getObject("due",OffsetDateTime.class),
        rs.getInt("stage"),rs.getBoolean("explained"),rs.getBoolean("released"),rs.getBoolean("accepted"));
  }

  void payable(long id) {
    var order = orders.get(id, null);
    if (!"COD".equals(order.payment().method()) && !"PAID".equals(order.payment().status())) {
      throw ApiException.bad("Đơn thanh toán trực tuyến phải được thanh toán trước khi giao");
    }
    if ("SEPAY".equals(order.payment().method())) sepay.assertNoReview(id);
  }

  private Map<String,Object> assigned(long id, CurrentUser actor) {
    role(actor, "SHIPPER");
    orders.lockOrder(id);
    var rows = db.queryForList("SELECT * FROM order_delivery WHERE order_id=? AND shipper_id=?", id, actor.id());
    if (rows.isEmpty()) throw ApiException.missing();
    var row = rows.get(0);
    if (!Set.of("WITH_SHIPPER","AT_WAREHOUSE","DELIVERED").contains(row.get("custody")))
      throw ApiException.bad("Kiện hàng đang chờ xử lý, không thể tiếp tục giao");
    return row;
  }

  private long event(long id, CurrentUser actor, String action, String note) {
    return db.queryForObject("INSERT INTO order_delivery_event(order_id,actor_id,action,note) VALUES(?,?,?,?) RETURNING id", Long.class,
        id, actor.id(), action, note);
  }

  @Transactional
  public DeliveryView assign(long id, long shipperId, CurrentUser actor) {
    staff(actor);
    orders.lockOrder(id);
    var order = orders.get(id, null);
    if (Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS (SELECT 1 FROM order_dispute WHERE order_id=? AND kind='DELIVERY_FAULT'
          AND fault_role='CUSTOMER' AND state='OPEN')
        """, Boolean.class, id))) throw ApiException.bad("Admin cần duyệt lần giao thất bại do khách");
    if (!Set.of("CONFIRMED", "SHIPPING").contains(order.status())) {
      throw ApiException.bad("Chỉ phân công đơn đã xác nhận hoặc cần giao lại");
    }
    availability.require(shipperId,availability.orderWindow(id));
    payable(id);
    var rows = db.queryForList("SELECT * FROM order_delivery WHERE order_id=?", id);
    boolean afterAccident = false, held = false;
    if (!rows.isEmpty()) {
      var previous = rows.get(0);
      boolean retry = "WITH_SHIPPER".equals(previous.get("custody"))
          && ((Number)previous.get("shipper_id")).longValue()==shipperId
          && Set.of("CUSTOMER_UNREACHABLE","CUSTOMER_REFUSED","CUSTOMER_RESCHEDULED")
              .contains(String.valueOf(previous.get("failure_kind")));
      held = retry;
      if (!retry && !"AT_WAREHOUSE".equals(previous.get("custody")))
        throw ApiException.bad("Cần xác nhận trả kho hoặc hoàn tất bàn giao trước khi đổi shipper");
      if (!Set.of("ASSIGNED", "FAILED").contains((String) previous.get("status"))) {
        throw ApiException.bad("Đơn đang giao hoặc đã giao, không thể phân công lại");
      }
      afterAccident = FailureKind.SHIPPER_ACCIDENT.name().equals(previous.get("failure_kind"));
      if (afterAccident && ((Number) previous.get("shipper_id")).longValue() == shipperId) {
        throw ApiException.bad("Vui lòng chọn shipper khác sau khi có báo cáo tai nạn");
      }
      if ("ASSIGNED".equals(previous.get("status"))
          && ((Number) previous.get("shipper_id")).longValue() == shipperId) return view(id);
    }
    if ("COD".equals(order.payment().method()) && !"PAID".equals(order.payment().status()))
      codLimits.requireAvailable(shipperId);
    if (!rows.isEmpty()) {
      db.update("""
          UPDATE order_delivery SET shipper_id=?,assigned_by=?,status='ASSIGNED',
            assigned_at=statement_timestamp(),started_at=NULL,failed_at=NULL,failure_reason=NULL,failure_kind=NULL
          WHERE order_id=?
          """, shipperId, actor.id(), id);
    } else {
      db.update("INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,assigned_at) VALUES(?,?,?,'ASSIGNED',statement_timestamp())",
          id, shipperId, actor.id());
    }
    if (afterAccident) event(id, actor, "SHIPPER_REASSIGNED", "Mộc đã phân công shipper khác tiếp tục giao đơn");
    else event(id, actor, "ASSIGNED", held ? "Giao lại với shipper đang giữ hàng" : "Phân công shipper #" + shipperId);
    return view(id);
  }

  @Transactional
  public DeliveryView start(long id, CurrentUser actor) {
    var delivery = assigned(id, actor);
    if ("OUT_FOR_DELIVERY".equals(delivery.get("status"))) return view(id);
    if (!"ASSIGNED".equals(delivery.get("status"))) throw ApiException.bad("Đơn chưa được phân công để bắt đầu giao");
    if ("AT_WAREHOUSE".equals(delivery.get("custody"))) availability.requireUnblocked(actor.id());
    if (delivery.get("redelivery_date") instanceof java.sql.Date day
        && day.toLocalDate().isAfter(LocalDate.now(VIETNAM))) {
      throw ApiException.bad("Chưa tới ngày khách hẹn giao lại");
    }
    var order = orders.get(id, null);
    if (!Set.of("CONFIRMED", "SHIPPING").contains(order.status())) throw ApiException.bad("Trạng thái đơn không cho phép giao");
    payable(id);
    if ("COD".equals(order.payment().method()) && !"PAID".equals(order.payment().status())
        && !"WITH_SHIPPER".equals(delivery.get("custody")))
      codLimits.requireAvailable(actor.id());
    db.update("UPDATE shop_order SET status='SHIPPING' WHERE id=?", id);
    db.update("UPDATE order_delivery SET custody='WITH_SHIPPER',status='OUT_FOR_DELIVERY',started_at=statement_timestamp() WHERE order_id=?", id);
    event(id, actor, "OUT_FOR_DELIVERY", "WITH_SHIPPER".equals(delivery.get("custody"))
        ? "Bắt đầu giao lại" : "Đã nhận hàng và bắt đầu giao");
    return view(id);
  }

  @Transactional
  public DeliveryView fail(long id, Failure input, CurrentUser actor) {
    var delivery = assigned(id, actor);
    var kind = input.kind();
    var redeliveryDate = input.redeliveryDate();
    String text = clean(input.reason());
    String kindName = kind == null ? null : kind.name();
    boolean pickupFailure = kind == FailureKind.SHIPPER_PICKUP_UNABLE;
    boolean rescheduled = kind == FailureKind.CUSTOMER_RESCHEDULED;
    if ((pickupFailure && input.assignedAt() == null) || (input.assignedAt() != null
        && !Boolean.TRUE.equals(db.queryForObject(
            "SELECT assigned_at=? FROM order_delivery WHERE order_id=?", Boolean.class, input.assignedAt(), id)))) {
      throw ApiException.bad("Lần phân công đã thay đổi. Vui lòng tải lại đơn.");
    }
    String nextStatus = rescheduled ? "ASSIGNED" : "FAILED";
    if (nextStatus.equals(delivery.get("status")) && text.equals(delivery.get("failure_reason"))
        && Objects.equals(kindName, delivery.get("failure_kind"))
        && (!rescheduled || Objects.equals(redeliveryDate,
            ((java.sql.Date) delivery.get("redelivery_date")).toLocalDate()))) return view(id);
    String orderStatus = orders.get(id, null).status();
    boolean assignedTask = "ASSIGNED".equals(delivery.get("status"));
    boolean scheduledRetry = assignedTask && "SHIPPING".equals(orderStatus)
        && "WITH_SHIPPER".equals(delivery.get("custody"));
    boolean outForDelivery = "OUT_FOR_DELIVERY".equals(delivery.get("status")) && "SHIPPING".equals(orderStatus);
    if (pickupFailure) {
      if (!"AT_WAREHOUSE".equals(delivery.get("custody")) || !assignedTask || scheduledRetry || !Set.of("CONFIRMED", "SHIPPING").contains(orderStatus))
        throw ApiException.bad("Chỉ báo không lấy được hàng trước khi nhận kiện");
    } else if (!outForDelivery && !(scheduledRetry && kind == FailureKind.SHIPPER_UNABLE
        && input.assignedAt() != null && input.startedAt() == null)) {
      throw ApiException.bad("Chỉ ghi nhận thất bại khi đơn đang giao hoặc đang chờ lần giao đã hẹn");
    }
    if (outForDelivery && ((input.assignedAt() != null && input.startedAt() == null)
        || (input.startedAt() != null && !Boolean.TRUE.equals(db.queryForObject(
            "SELECT started_at=? FROM order_delivery WHERE order_id=?", Boolean.class, input.startedAt(), id)))))
      throw ApiException.bad("Lần giao đã thay đổi. Vui lòng tải lại đơn.");
    if ((pickupFailure || kind == null || kind == FailureKind.SHIPPER_UNABLE) && text.isBlank())
      throw ApiException.bad("Vui lòng nhập lý do shipper không thể thực hiện");
    if (rescheduled && (redeliveryDate == null || redeliveryDate.isBefore(LocalDate.now(VIETNAM))))
      throw ApiException.bad("Chọn ngày giao lại từ hôm nay trở đi");
    if (!rescheduled && redeliveryDate != null) throw ApiException.bad("Ngày giao lại chỉ áp dụng khi khách hẹn lại");
    boolean customerFailure = kind == FailureKind.CUSTOMER_UNREACHABLE || kind == FailureKind.CUSTOMER_REFUSED;
    db.update("""
        UPDATE order_delivery SET status=?,failure_kind=?,failure_reason=?,failed_at=CURRENT_TIMESTAMP,
          started_at=NULL,redelivery_date=CASE WHEN ? THEN redelivery_date ELSE ? END WHERE order_id=?
        """, nextStatus, kindName, text, assignedTask && !rescheduled, redeliveryDate, id);
    String outcome = rescheduled || customerFailure || pickupFailure ? kindName
        : kind == null && text.startsWith("Khách hẹn lại: ") ? "CUSTOMER_RESCHEDULED"
        : kind == null && text.startsWith("Không liên hệ được khách: ") ? "CUSTOMER_UNREACHABLE" : "FAILED";
    promises.attempt(id, outcome, text);
    String incident = "delivery-" + event(id, actor, kindName == null ? "FAILED" : kindName, text);
    if (customerFailure) {
      int attempts = db.queryForObject("""
          SELECT COUNT(*) FROM order_delivery_event WHERE order_id=?
            AND action IN ('CUSTOMER_UNREACHABLE','CUSTOMER_REFUSED')
          """, Integer.class, id);
      if (attempts >= 3) db.update("""
          INSERT INTO order_dispute(order_id,kind,note,subject_id,fault_role,incident)
          SELECT id,'DELIVERY_FAULT',?,user_id,'CUSTOMER',? FROM shop_order WHERE id=?
          """, "Đã ghi nhận " + attempts + " lần giao thất bại do khách. " + text.substring(0, Math.min(400, text.length())), incident, id);
    } else if (!rescheduled && !pickupFailure && kind != FailureKind.SHIPPER_ACCIDENT) {
      db.update("""
          INSERT INTO order_dispute(order_id,kind,note,subject_id,fault_role,incident)
          VALUES (?,'DELIVERY_FAULT',?,?,'SHIPPER',?)
          """, id, text.isBlank() ? "Shipper báo giao thất bại" : text, actor.id(), incident);
    }
    return view(id);
  }

  @Transactional
  public DeliveryView complete(long id, UUID key, long collected, String note, byte[] photo, CurrentUser actor) {
    var delivery = assigned(id, actor);
    if ("DELIVERED".equals(delivery.get("status")) && key.toString().equals(delivery.get("completion_key"))) return view(id);
    if (!"OUT_FOR_DELIVERY".equals(delivery.get("status"))
        || !"SHIPPING".equals(orders.get(id, null).status())) {
      throw ApiException.bad("Chỉ xác nhận đã giao cho đơn đang giao");
    }
    if (photo == null || photo.length == 0 || photo.length > 5 * 1024 * 1024) throw ApiException.bad("Cần ảnh minh chứng giao hàng");
    var order = orders.get(id, null);
    long expected = "COD".equals(order.payment().method()) && !"PAID".equals(order.payment().status()) ? order.total() : 0;
    if (collected != expected) throw ApiException.bad("Số tiền thu phải đúng " + expected + " đồng");
    payable(id);
    String text = clean(note);
    // Serialize the completion timestamp with payroll settlement for this shipper.
    db.queryForObject("SELECT id FROM app_user WHERE id=? FOR NO KEY UPDATE", Long.class, actor.id());
    db.update("INSERT INTO order_delivery_photo(order_id,content) VALUES(?,?)", id, photo);
    db.update("""
        UPDATE order_delivery SET custody='DELIVERED',status='DELIVERED',completed_at=statement_timestamp(),
          completion_key=?,cod_collected=?,note=? WHERE order_id=?
        """, key.toString(), collected, text, id);
    db.update("""
        UPDATE shop_order SET status='DELIVERED',
          delivered_at=(SELECT completed_at FROM order_delivery WHERE order_id=?)
        WHERE id=?
        """, id, id);
    payments.codDelivered(id);
    promises.attempt(id, "DELIVERED", text);
    event(id, actor, "DELIVERED", text);
    return view(id);
  }

  public byte[] photo(long id, CurrentUser actor) {
    read(id, actor);
    return db.query("SELECT content FROM order_delivery_photo WHERE order_id=?",
        (rs, n) -> rs.getBytes(1), id).stream().findFirst().orElseThrow(ApiException::missing);
  }

  private String clean(String value) {
    String text = value == null ? "" : value.trim();
    if (text.length() > 500) throw ApiException.bad("Nội dung tối đa 500 ký tự");
    return text;
  }
}
