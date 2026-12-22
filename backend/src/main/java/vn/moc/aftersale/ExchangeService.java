package vn.moc.aftersale;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.LongStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.common.ApiException;
import vn.moc.delivery.DeliveryPhoto;
import vn.moc.delivery.DeliveryPromiseService;
import vn.moc.delivery.ShipperAvailability;
import vn.moc.order.OrderContact;
import vn.moc.order.OrderRepository;
import vn.moc.order.OrderView;

@Service
public class ExchangeService {
  private static final ZoneId PICKUP_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final String SELECT = """
      SELECT id, order_id, status, reason, decision_note, completion_note, requested_at, return_picked_up_at,
        return_inspected_at, return_shipper_id,
        (SELECT name FROM app_user u WHERE u.id=order_exchange.return_shipper_id) AS return_shipper_name,
        return_pickup_date, replacement_shipper_id,
        (SELECT name FROM app_user u WHERE u.id=order_exchange.replacement_shipper_id) AS replacement_shipper_name,
        replacement_promised_date, replacement_revised_eta, replacement_revision_reason, completed_at,
        replacement_eta_from,
        (SELECT min_days FROM moc_delivery_promise d WHERE d.order_id=order_exchange.order_id) AS original_min_days,
        EXISTS(SELECT 1 FROM order_exchange_handoff_photo p WHERE p.exchange_id=order_exchange.id AND p.kind='pickup'),
        EXISTS(SELECT 1 FROM order_exchange_handoff_photo p WHERE p.exchange_id=order_exchange.id AND p.kind='delivery'),
        contact_recipient,contact_phone,contact_address,
        CASE WHEN rejected_return_pending THEN 'AWAITING_RETURN_TO_CUSTOMER'
             WHEN rejected_returned_at IS NOT NULL THEN 'RETURNED_TO_CUSTOMER' END AS rejected_return_status,
        pickup_failure_note,replacement_failure_note
      FROM order_exchange
      """;
  private final JdbcTemplate db;
  private final OrderRepository orders;
  private final DeliveryPhoto photos;
  private final ShipperAvailability availability;

  private final int windowDays;
  private final int windowMinutes;

  public ExchangeService(JdbcTemplate db, OrderRepository orders, DeliveryPhoto photos, ShipperAvailability availability,
      @Value("${moc.exchange.window-days:7}") int windowDays,
      @Value("${moc.exchange.window-minutes:0}") int windowMinutes) {
    if (windowDays < 1 || windowDays > 365)
      throw new IllegalArgumentException("EXCHANGE_WINDOW_DAYS must be between 1 and 365");
    if (windowMinutes < 0)
      throw new IllegalArgumentException("EXCHANGE_WINDOW_MINUTES must be zero or positive");
    this.db = db;
    this.orders = orders;
    this.photos = photos;
    this.availability = availability;
    this.windowDays = windowDays;
    this.windowMinutes = windowMinutes;
  }

  public record Line(long productId, String productName, int quantity, Long sourceExchangeId,
      Long replacementProductId, String replacementProductName, Long replacementUnitPrice,
      Long secondReplacementProductId, String secondReplacementProductName, Long secondReplacementUnitPrice,
      ProductImage originalImage, ProductImage replacementImage, ProductImage secondReplacementImage,
      Integer replacementQuantity) {
    public int outgoingQuantity() {
      return replacementQuantity == null ? quantity : replacementQuantity;
    }
  }
  public record ProductImage(String sku, String imageUrl) {}
  public record EligibleItem(long productId, String productName, int quantity, long unitPrice,
      Long sourceExchangeId, OffsetDateTime exchangeDeadline) {}
  private record ItemSource(long productId, Long exchangeId) {}
  public record Replacement(long id, String name, long price, int stock, String sku, String imageUrl) {}
  public record Evidence(long id, String mediaType) {}
  public record Exchange(long id, long orderId, String status, String reason, String decisionNote,
      String completionNote, OffsetDateTime requestedAt, OffsetDateTime returnPickedUpAt,
      OffsetDateTime returnInspectedAt, Long returnShipperId, String returnShipperName, LocalDate returnPickupDate,
      ReplacementSchedule replacementSchedule, DeliveryDates replacementDefaultEta, boolean hasPickupPhoto,
      boolean hasDeliveryPhoto, OrderContact contact, List<Line> lines, List<Evidence> evidence,
      String rejectedReturnStatus, String pickupFailureNote, String replacementFailureNote) {}
  public record Pickup(long id, long orderId, String recipient, String phone, String address, LocalDate returnPickupDate,
      OffsetDateTime returnPickedUpAt) {}
  public record DeliveryDates(LocalDate etaFrom, LocalDate promisedDate) {}
  public record ReplacementSchedule(long shipperId, String shipperName, LocalDate etaFrom, LocalDate promisedDate,
      LocalDate revisedEta, String revisionReason, OffsetDateTime deliveredAt) {}
  public record ReplacementDelivery(long id, long orderId, String recipient, String phone, String address,
      LocalDate etaFrom, LocalDate promisedDate, LocalDate revisedEta, OffsetDateTime deliveredAt) {}
  public record ShipperExchange(long id, long orderId, String task, String status, boolean actionable,
      OffsetDateTime completedAt, OrderContact contact, LocalDate returnPickupDate,
      LocalDate etaFrom, LocalDate promisedDate, LocalDate revisedEta, List<Line> lines, String failureNote) {}
  public record ShipperOriginalOrder(long id, String status, OffsetDateTime createdAt, long total,
      List<OrderView.Item> items) {}
  public record State(List<Exchange> requests, List<EligibleItem> eligibleItems, List<Replacement> replacements,
      OffsetDateTime exchangeDeadline, boolean exchangeExpired, int exchangeWindowDays,
      Integer exchangeWindowMinutes) {}
  public record LabelOrder(long exchangeId, OrderView order, OrderContact contact, List<Line> lines) {}
  private record Header(long id, long orderId, String status, String reason, String decisionNote,
      String completionNote, OffsetDateTime requestedAt, OffsetDateTime returnPickedUpAt,
      OffsetDateTime returnInspectedAt, Long returnShipperId, String returnShipperName, LocalDate returnPickupDate,
      ReplacementSchedule replacementSchedule, Integer originalMinDays, boolean hasPickupPhoto, boolean hasDeliveryPhoto,
      OrderContact contact, String rejectedReturnStatus, String pickupFailureNote, String replacementFailureNote) {
    LocalDate requestDate() {
      return requestedAt.atZoneSameInstant(PICKUP_ZONE).toLocalDate();
    }

    LocalDate pickupFromDate() {
      return returnPickupDate == null ? requestDate() : returnPickupDate;
    }

    DeliveryDates replacementDefaultEta(LocalDate today) {
      var estimate = DeliveryPromiseService.replacementEstimate(originalMinDays);
      return new DeliveryDates(today.plusDays(estimate.minDays()), today.plusDays(estimate.maxDays()));
    }
  }

  public State customer(long orderId, long owner) {
    var order = orders.get(orderId, owner);
    var requests = list("WHERE order_id=? ORDER BY id DESC", orderId);
    var deliveredAt = db.queryForObject("SELECT delivered_at FROM shop_order WHERE id=?", OffsetDateTime.class, orderId);
    var held = heldItems(orderId, deliveredAt);
    var deadline = held.stream().map(EligibleItem::exchangeDeadline).filter(Objects::nonNull)
        .max(Comparator.comparing(OffsetDateTime::toInstant)).orElse(deadlineFrom(deliveredAt));
    var now = OffsetDateTime.now();
    boolean expired = deadline != null && !now.isBefore(deadline);
    boolean canRequest = "DELIVERED".equals(order.status()) && "PAID".equals(order.payment().status())
        && !hasRejectedRequest(requests)
        && requests.stream().noneMatch(request -> Set.of("REQUESTED", "APPROVED").contains(request.status()))
        && !hasLegacyReturn(orderId);
    var remaining = canRequest ? held.stream()
        .filter(item -> item.exchangeDeadline() != null && now.isBefore(item.exchangeDeadline())).toList()
        : List.<EligibleItem>of();
    long maxPrice = remaining.stream()
        .sorted(Comparator.comparingLong(EligibleItem::unitPrice).reversed())
        .flatMapToLong(item -> LongStream.generate(item::unitPrice).limit(Math.min(item.quantity(), 2)))
        .limit(2).sum();
    var replacements = maxPrice == 0 ? List.<Replacement>of() : db.query("""
        SELECT id,name,selling_price(product) AS price,sellable(id,stock) AS stock,sku,image_url FROM product WHERE active AND sellable(id,stock)>0 AND selling_price(product)<=?
        ORDER BY price DESC,id
        """, (rs, n) -> new Replacement(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4), rs.getString(5), rs.getString(6)), maxPrice);
    return new State(requests, remaining, replacements, deadline, expired, windowDays,
        windowMinutes > 0 ? windowMinutes : null);
  }

  private static boolean hasRejectedRequest(List<Exchange> requests) {
    return requests.stream().anyMatch(request -> "REJECTED".equals(request.status()));
  }

  private OffsetDateTime deadlineFrom(OffsetDateTime receivedAt) {
    return receivedAt == null ? null
        : receivedAt.plusMinutes(windowMinutes > 0 ? windowMinutes : windowDays * 1440L);
  }

  public List<Exchange> queue(String status, int page) {
    if (page < 0 || page > 10000 || !Set.of("", "REQUESTED", "APPROVED", "REJECTED", "COMPLETED", "CANCELLED",
        "AWAITING_INSPECTION", "PICKUP_ASSIGNMENT", "AWAITING_RETURN_TO_CUSTOMER",
        "PICKUP_FAILED", "REPLACEMENT_FAILED").contains(status))
      throw ApiException.bad("Bộ lọc không hợp lệ");
    if ("PICKUP_ASSIGNMENT".equals(status)) {
      return list("WHERE status='APPROVED' AND return_picked_up_at IS NULL AND return_shipper_id IS NULL"
          + " ORDER BY id DESC LIMIT 26 OFFSET ?", page * 25);
    }
    if ("AWAITING_INSPECTION".equals(status)) {
      return list("WHERE status='APPROVED' AND return_picked_up_at IS NOT NULL AND return_inspected_at IS NULL"
          + " ORDER BY return_picked_up_at DESC, id DESC LIMIT 26 OFFSET ?", page * 25);
    }
    if ("AWAITING_RETURN_TO_CUSTOMER".equals(status)) {
      return list("WHERE rejected_return_pending ORDER BY id DESC LIMIT 26 OFFSET ?", page * 25);
    }
    if ("PICKUP_FAILED".equals(status)) {
      return list("WHERE status='APPROVED' AND pickup_failure_note IS NOT NULL ORDER BY id DESC LIMIT 26 OFFSET ?", page * 25);
    }
    if ("REPLACEMENT_FAILED".equals(status)) {
      return list("WHERE status='APPROVED' AND replacement_failure_note IS NOT NULL ORDER BY id DESC LIMIT 26 OFFSET ?", page * 25);
    }
    return status.isEmpty() ? list("ORDER BY id DESC LIMIT 26 OFFSET ?", page * 25)
        : list("WHERE status=? ORDER BY id DESC LIMIT 26 OFFSET ?", status, page * 25);
  }

  @Transactional(readOnly = true)
  public Exchange detail(long id) {
    return list("WHERE id=?", id).stream().findFirst().orElseThrow(ApiException::missing);
  }

  @Transactional(readOnly = true)
  public ShipperExchange shipperDetail(long id, long shipperId, String task) {
    var exchange = assignedExchange(id, shipperId);
    var schedule = exchange.replacementSchedule();
    boolean assignedDelivery = schedule != null && schedule.shipperId() == shipperId;
    boolean delivery = task == null ? assignedDelivery : "delivery".equals(task);
    if (delivery ? !assignedDelivery : !Objects.equals(exchange.returnShipperId(), shipperId))
      throw ApiException.missing();
    var completedAt = delivery ? schedule.deliveredAt() : exchange.returnPickedUpAt();
    String failureNote = delivery ? exchange.replacementFailureNote() : exchange.pickupFailureNote();
    var contact = exchange.contact();
    if (contact == null) {
      var order = orders.get(exchange.orderId(), null);
      contact = new OrderContact(order.recipient(), order.phone(), order.address());
    }
    return new ShipperExchange(id, exchange.orderId(), delivery ? "delivery" : "pickup", exchange.status(),
        "APPROVED".equals(exchange.status()) && completedAt == null && failureNote == null, completedAt, contact,
        delivery ? null : exchange.pickupFromDate(), delivery ? schedule.etaFrom() : null,
        delivery ? schedule.promisedDate() : null, delivery ? schedule.revisedEta() : null, lines(id), failureNote);
  }

  @Transactional(readOnly = true)
  public ShipperOriginalOrder shipperOriginalOrder(long id, long shipperId) {
    var order = orders.get(assignedExchange(id, shipperId).orderId(), null);
    return new ShipperOriginalOrder(order.id(), order.status(), order.createdAt(), order.total(), order.items());
  }

  private Header assignedExchange(long id, long shipperId) {
    return headers("WHERE id=? AND (return_shipper_id=? OR replacement_shipper_id=?)", id, shipperId, shipperId)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  public LabelOrder shippingLabel(long exchangeId, Long owner) {
    var exchange = headers("WHERE id=?", exchangeId).stream().findFirst().orElseThrow(ApiException::missing);
    var order = orders.get(exchange.orderId(), owner);
    if (!Set.of("APPROVED", "COMPLETED").contains(exchange.status()))
      throw ApiException.bad("Chỉ có thể tải mã vận đơn cho yêu cầu đổi hàng đã được duyệt");
    return new LabelOrder(exchange.id(), order, exchange.contact(), lines(exchange.id()));
  }

  @Transactional
  public State request(long orderId, long owner, ExchangeController.Request input, List<ExchangeEvidence> evidence) {
    orders.lockOrder(orderId);
    var state = customer(orderId, owner);
    if (exists("SELECT EXISTS(SELECT 1 FROM order_exchange WHERE order_id=? AND request_key=?)", orderId, input.requestKey()))
      return state;
    if (hasRejectedRequest(state.requests()))
      throw ApiException.bad("Đơn hàng này đã có yêu cầu đổi trả bị từ chối và không thể gửi yêu cầu mới");
    if (state.exchangeExpired())
      throw ApiException.bad("Đã hết thời hạn gửi yêu cầu đổi trả hàng");
    if (evidence.stream().noneMatch(file -> file.mediaType().startsWith("video/")))
      throw ApiException.bad("Vui lòng gửi video mở hộp");
    var remaining = new HashMap<ItemSource, EligibleItem>();
    state.eligibleItems().forEach(line -> remaining.put(new ItemSource(line.productId(), line.sourceExchangeId()), line));
    var selection = new ArrayList<Line>();
    var replacementIds = new TreeSet<Long>();
    Long combinedId = input.combinedReplacementProductId();
    if (combinedId != null) {
      if (input.items().stream().mapToLong(ExchangeController.Item::quantity).sum() != 2
          || input.items().stream().anyMatch(item -> item.replacementProductId() != null
              || item.secondReplacementProductId() != null))
        throw ApiException.bad("Đổi gộp cần đúng 2 sản phẩm trả và 1 sản phẩm thay thế");
      replacementIds.add(combinedId);
    } else {
      for (var item : input.items()) {
        replacementIds.add(item.firstReplacementId());
        if (item.secondReplacementProductId() != null) {
          if (item.replacementProductId() == null || item.secondReplacementProductId() == item.firstReplacementId())
            throw ApiException.bad("Vui lòng chọn hai sản phẩm đổi khác nhau");
          replacementIds.add(item.secondReplacementProductId());
        }
      }
    }
    var replacements = new HashMap<Long, Replacement>();
    for (long replacementId : replacementIds) {
      db.query("SELECT id,name,selling_price(product) AS price,sellable(id,stock) AS stock,sku,image_url FROM product WHERE id=? AND active FOR SHARE",
          (rs, n) -> new Replacement(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4), rs.getString(5), rs.getString(6)), replacementId)
          .forEach(product -> replacements.put(product.id(), product));
    }
    var requestedStock = new HashMap<Long, Integer>();
    Replacement combined = combinedId == null ? null : replacements.get(combinedId);
    if (combinedId != null && combined == null)
      throw ApiException.bad("Sản phẩm đổi không còn khả dụng");
    long combinedBudget = 0;
    for (var requested : input.items()) {
      var line = remaining.remove(new ItemSource(requested.productId(), requested.sourceExchangeId()));
      if (line == null || requested.quantity() > line.quantity())
        throw ApiException.bad("Sản phẩm hoặc số lượng đổi không hợp lệ");
      if (combined != null) {
        combinedBudget += line.unitPrice() * requested.quantity();
        var outgoing = selection.isEmpty() ? combined : null;
        selection.add(new Line(line.productId(), line.productName(), requested.quantity(), line.sourceExchangeId(),
            outgoing == null ? null : outgoing.id(), outgoing == null ? null : outgoing.name(),
            outgoing == null ? null : outgoing.price(), null, null, null, null, null, null, outgoing == null ? 0 : 1));
        continue;
      }
      var first = replacements.get(requested.firstReplacementId());
      var secondId = requested.secondReplacementProductId();
      var second = secondId == null ? null : replacements.get(secondId);
      if (first == null || (secondId != null && second == null))
        throw ApiException.bad("Sản phẩm đổi không còn khả dụng");
      if (first.price() > line.unitPrice() || (second != null && second.price() > line.unitPrice() - first.price()))
        throw ApiException.bad("Tổng giá sản phẩm đổi phải bằng hoặc thấp hơn giá của sản phẩm cần đổi");
      checkStock(requestedStock, first, requested.quantity());
      if (second != null) checkStock(requestedStock, second, requested.quantity());
      selection.add(new Line(line.productId(), line.productName(), requested.quantity(), line.sourceExchangeId(),
          first.id(), first.name(), first.price(), secondId,
          second == null ? null : second.name(), second == null ? null : second.price(), null, null, null, null));
    }
    if (combined != null) {
      if (combined.price() > combinedBudget)
        throw ApiException.bad("Giá sản phẩm thay thế phải bằng hoặc thấp hơn tổng giá 2 sản phẩm trả");
      checkStock(requestedStock, combined, 1);
    }
    var contact = input.contact();
    long id = db.queryForObject("""
        INSERT INTO order_exchange(order_id,request_key,reason,contact_recipient,contact_phone,contact_address)
        VALUES(?,?,?,?,?,?) RETURNING id
        """, Long.class, orderId, input.requestKey(), input.reason().trim(), contact.recipient(), contact.phone(), contact.address());
    for (var line : selection) {
      db.update("""
          INSERT INTO order_exchange_line(exchange_id,product_id,product_name,quantity,source_exchange_id,
            replacement_product_id,replacement_product_name,replacement_unit_price,
            second_replacement_product_id,second_replacement_product_name,second_replacement_unit_price,replacement_quantity)
          VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
          """, id, line.productId(), line.productName(), line.quantity(), line.sourceExchangeId(), line.replacementProductId(),
          line.replacementProductName(), line.replacementUnitPrice(), line.secondReplacementProductId(),
          line.secondReplacementProductName(), line.secondReplacementUnitPrice(), line.replacementQuantity());
    }
    for (var file : evidence) {
      db.update("INSERT INTO order_exchange_evidence(exchange_id,media_type,content) VALUES(?,?,?)",
          id, file.mediaType(), file.content());
    }
    return customer(orderId, owner);
  }

  private static void checkStock(Map<Long, Integer> requestedStock, Replacement product, int quantity) {
    if (requestedStock.merge(product.id(), quantity, Integer::sum) > product.stock())
      throw ApiException.bad("Không đủ tồn kho để đổi sản phẩm " + product.name());
  }

  @Transactional
  public State cancel(long orderId, long id, long owner) {
    orders.lockOrder(orderId);
    orders.get(orderId, owner);
    var header = headers("WHERE id=? AND order_id=?", id, orderId).stream()
        .findFirst().orElseThrow(ApiException::missing);
    if ("CANCELLED".equals(header.status())) return customer(orderId, owner);
    if (!Set.of("REQUESTED", "APPROVED").contains(header.status()) || header.returnPickedUpAt() != null)
      throw ApiException.bad("Chỉ có thể hủy yêu cầu đổi khi hàng trả chưa được lấy");
    if ("APPROVED".equals(header.status())) releaseReplacementStock(id);
    db.update("UPDATE order_exchange SET status='CANCELLED' WHERE id=?", id);
    return customer(orderId, owner);
  }

  private void releaseReplacementStock(long id) {
    replacementQuantities(id).forEach((productId, quantity) ->
        vn.moc.admin.Inventory.restore(db,productId,quantity,null,id));
  }

  private Header lockExchange(long id) {
    var header = headers("WHERE id=?", id).stream().findFirst().orElseThrow(ApiException::missing);
    orders.lockOrder(header.orderId());
    return headers("WHERE id=?", id).get(0);
  }

  @Transactional
  public void assignPickup(long id, long shipperId, LocalDate pickupDate) {
    var header = lockExchange(id);
    if (!"APPROVED".equals(header.status()) || header.returnPickedUpAt() != null)
      throw ApiException.bad("Chỉ phân công lấy hàng cho yêu cầu đã duyệt và chưa lấy hàng trả");
    if (pickupDate != null && pickupDate.isBefore(header.requestDate()))
      throw ApiException.bad("Ngày lấy hàng không được trước ngày gửi yêu cầu đổi hàng");
    availability.require(shipperId,window(header,"pickup",pickupDate));
    db.update("UPDATE order_exchange SET return_shipper_id=?, return_pickup_date=COALESCE(?, return_pickup_date), pickup_failure_note=NULL WHERE id=?",
        shipperId, pickupDate, id);
  }

  public ShipperAvailability.Options candidates(long id,String task,LocalDate date,String query) {
    var header = headers("WHERE id=?",id).stream().findFirst().orElseThrow(ApiException::missing);
    return availability.options(window(header,task,date),query);
  }

  private ShipperAvailability.Window window(Header header,String task,LocalDate date) {
    var today = LocalDate.now(PICKUP_ZONE);
    if ("pickup".equals(task)) {
      var day = date == null ? header.pickupFromDate() : date;
      if (day.isBefore(today)) day = today;
      return new ShipperAvailability.Window(day,day);
    }
    var schedule = header.replacementSchedule();
    if (schedule == null) {
      var estimate = header.replacementDefaultEta(today);
      return date == null ? new ShipperAvailability.Window(estimate.etaFrom(),estimate.promisedDate())
          : new ShipperAvailability.Window(date,date);
    }
    var end = schedule.revisedEta() == null ? schedule.promisedDate() : schedule.revisedEta();
    return new ShipperAvailability.Window(schedule.etaFrom(),date == null ? end : date);
  }

  @Transactional
  public void assignReplacement(long id, long shipperId, LocalDate date, String reason) {
    var header = lockExchange(id);
    if (!"APPROVED".equals(header.status()) || header.returnInspectedAt() == null)
      throw ApiException.bad("Chỉ phân công giao hàng thay thế sau khi đã kiểm tra hàng hoàn");
    var schedule = header.replacementSchedule();
    var currentDate = schedule == null ? null : (schedule.revisedEta() == null ? schedule.promisedDate() : schedule.revisedEta());
    var today = LocalDate.now(PICKUP_ZONE);
    boolean dateChanged = date != null && !date.equals(currentDate);
    if (dateChanged && date.isBefore(today))
      throw ApiException.bad("Ngày giao dự kiến phải từ hôm nay trở đi");
    if (schedule != null && dateChanged && (reason == null || reason.isBlank()))
      throw ApiException.bad("Vui lòng nhập lý do đổi lịch giao");
    availability.require(shipperId,window(header,"replacement-delivery",date));
    if (schedule == null) {
      var estimate = date == null ? header.replacementDefaultEta(today) : new DeliveryDates(null, date);
      db.update("""
          UPDATE order_exchange SET replacement_shipper_id=?, replacement_eta_from=?, replacement_promised_date=? WHERE id=?
          """, shipperId, estimate.etaFrom(), estimate.promisedDate(), id);
    } else if (dateChanged) {
      db.update("""
          UPDATE order_exchange SET replacement_shipper_id=?, replacement_revised_eta=?, replacement_revision_reason=?,
            replacement_failure_note=NULL WHERE id=?
          """, shipperId, date, reason.trim(), id);
    } else {
      db.update("UPDATE order_exchange SET replacement_shipper_id=?,replacement_failure_note=NULL WHERE id=?", shipperId, id);
    }
  }

  public List<ReplacementDelivery> replacementDeliveries(long shipperId, int page, Long exchangeId, boolean includeCompleted) {
    if (page < 0 || page > 10000) throw ApiException.bad("Trang không hợp lệ");
    return db.query("""
        SELECT x.id,x.order_id,COALESCE(x.contact_recipient,o.recipient),COALESCE(x.contact_phone,o.phone),
          COALESCE(x.contact_address,o.address),x.replacement_eta_from,x.replacement_promised_date,x.replacement_revised_eta,x.completed_at
        FROM order_exchange x JOIN shop_order o ON o.id=x.order_id
        WHERE x.replacement_shipper_id=? AND (x.status='APPROVED' OR (? AND x.status='COMPLETED'))
          AND (CAST(? AS BIGINT) IS NULL OR x.id=?)
        ORDER BY COALESCE(x.replacement_revised_eta,x.replacement_promised_date), x.id DESC LIMIT 26 OFFSET ?
        """, (rs, n) -> new ReplacementDelivery(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
        rs.getString(5), rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class),
        rs.getObject(8, LocalDate.class), rs.getObject(9, OffsetDateTime.class)),
        shipperId, includeCompleted, exchangeId, exchangeId, page * 25);
  }

  @Transactional
  public void completeReplacement(long id, long shipperId, MultipartFile photo) {
    var header = lockExchange(id);
    var schedule = header.replacementSchedule();
    if (schedule == null || schedule.shipperId() != shipperId) throw ApiException.missing();
    if ("COMPLETED".equals(header.status())) return;
    if (!"APPROVED".equals(header.status())) throw ApiException.bad("Yêu cầu này không còn chờ giao hàng thay thế");
    if (header.replacementFailureNote() != null)
      throw ApiException.bad("Chờ cửa hàng phân công lại lượt giao hàng thay thế");
    saveHandoffPhoto(id, "delivery", photo);
    lockPayroll(shipperId);
    db.update("""
        UPDATE order_exchange SET status='COMPLETED', completion_note='Đã giao hàng thay thế',
          completed_by=?, completed_at=statement_timestamp() WHERE id=?
        """, shipperId, id);
  }

  public List<Pickup> pickups(long shipperId, int page, Long exchangeId, boolean completed, boolean includeCompleted) {
    if (page < 0 || page > 10000) throw ApiException.bad("Trang không hợp lệ");
    String stage = includeCompleted ? "(x.status='APPROVED' OR x.return_picked_up_at IS NOT NULL)"
        : completed ? "x.return_picked_up_at IS NOT NULL" : "x.status='APPROVED' AND x.return_picked_up_at IS NULL";
    return db.query("""
        SELECT * FROM (
          SELECT x.id,x.order_id,COALESCE(x.contact_recipient,o.recipient),COALESCE(x.contact_phone,o.phone),COALESCE(x.contact_address,o.address),
            COALESCE(x.return_pickup_date, (x.requested_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date) AS pickup_from_date,
            x.return_picked_up_at
          FROM order_exchange x JOIN shop_order o ON o.id=x.order_id
          WHERE x.return_shipper_id=? AND %s
            AND (CAST(? AS BIGINT) IS NULL OR x.id=?)
        ) pickups
        ORDER BY CASE WHEN return_picked_up_at IS NULL THEN pickup_from_date END NULLS LAST,
          return_picked_up_at DESC NULLS LAST, id DESC LIMIT 26 OFFSET ?
        """.formatted(stage), (rs, n) -> new Pickup(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
            rs.getString(5), rs.getObject(6, LocalDate.class), rs.getObject(7, OffsetDateTime.class)),
        shipperId, exchangeId, exchangeId, page * 25);
  }

  @Transactional
  public void pickup(long id, long shipperId, MultipartFile photo) {
    var header = lockExchange(id);
    if (!Objects.equals(header.returnShipperId(), shipperId)) throw ApiException.missing();
    if (header.returnPickedUpAt() != null) return;
    if (!"APPROVED".equals(header.status()))
      throw ApiException.bad("Yêu cầu này không còn chờ lấy hàng trả");
    if (header.pickupFailureNote() != null)
      throw ApiException.bad("Chờ cửa hàng phân công lại lượt lấy hàng");
    saveHandoffPhoto(id, "pickup", photo);
    lockPayroll(shipperId);
    markPickedUp(id);
  }

  private void lockPayroll(long shipperId) {
    db.queryForObject("SELECT id FROM app_user WHERE id=? FOR NO KEY UPDATE", Long.class, shipperId);
  }

  private void saveHandoffPhoto(long id, String kind, MultipartFile photo) {
    db.update("INSERT INTO order_exchange_handoff_photo(exchange_id,kind,content) VALUES(?,?,?)",
        id, kind, photos.normalize(photo));
  }

  public byte[] handoffPhoto(long id, String kind) {
    return db.query("SELECT content FROM order_exchange_handoff_photo WHERE exchange_id=? AND kind=?",
        (rs, n) -> rs.getBytes(1), id, kind).stream().findFirst().orElseThrow(ApiException::missing);
  }

  @Transactional
  public void reportHandoffFailure(long id, long shipperId, boolean delivery, String reason) {
    var header = lockExchange(id);
    var schedule = header.replacementSchedule();
    Long assigned = delivery ? (schedule == null ? null : Long.valueOf(schedule.shipperId())) : header.returnShipperId();
    if (!Objects.equals(assigned, shipperId)) throw ApiException.missing();
    if (!"APPROVED".equals(header.status()) || (!delivery && header.returnPickedUpAt() != null))
      throw ApiException.bad("Lượt bàn giao đã kết thúc");
    String column = delivery ? "replacement_failure_note" : "pickup_failure_note";
    db.update("UPDATE order_exchange SET " + column + " = ? WHERE id=? AND " + column + " IS NULL", reason.strip(), id);
  }

  private void markPickedUp(long id) {
    db.update("""
        UPDATE order_exchange SET return_picked_up_at=statement_timestamp()
        WHERE id=? AND return_picked_up_at IS NULL
        """, id);
  }

  @Transactional
  public void transition(long id, long staff, String status, String note, boolean replacementInStore) {
    String decisionNote = note == null || note.isBlank() ? null : note.trim();
    if (decisionNote == null && !"APPROVED".equals(status))
      throw ApiException.bad("Vui lòng nhập nội dung xử lý yêu cầu");
    var header = lockExchange(id);
    if (header.status().equals(status)) return;
    if ("RETURNED_TO_CUSTOMER".equals(status)) {
      if ("RETURNED_TO_CUSTOMER".equals(header.rejectedReturnStatus())) return;
      if (!"AWAITING_RETURN_TO_CUSTOMER".equals(header.rejectedReturnStatus()))
        throw ApiException.bad("Yêu cầu không có kiện hàng chờ trả lại khách");
      db.update("""
          UPDATE order_exchange SET rejected_return_pending=FALSE,rejected_returned_at=CURRENT_TIMESTAMP,
            rejected_returned_by=?,rejected_return_note=? WHERE id=?
          """, staff, decisionNote, id);
      return;
    }
    if ("APPROVED".equals(header.status()) && "PICKED_UP".equals(status)) {
      if (header.returnPickedUpAt() != null) return;
      if (header.returnShipperId() != null)
        throw ApiException.bad("Shipper được phân công cần xác nhận lấy hàng kèm ảnh");
      markPickedUp(id);
      return;
    }
    if ("APPROVED".equals(header.status()) && "INSPECTED".equals(status) && header.returnPickedUpAt() != null) {
      db.update("""
          UPDATE order_exchange SET return_inspected_at=CURRENT_TIMESTAMP
          WHERE id=? AND return_inspected_at IS NULL
          """, id);
      return;
    }
    if ("REQUESTED".equals(header.status()) && "APPROVED".equals(status)) {
      for (var entry : replacementQuantities(id).entrySet()) {
        vn.moc.admin.Inventory.take(db,entry.getKey(),entry.getValue(),null,id);
      }
    } else if ("APPROVED".equals(header.status()) && "REJECTED".equals(status)) {
      if (header.returnInspectedAt() == null)
        throw ApiException.bad("Chỉ từ chối đổi hàng sau khi đã nhận và kiểm tra hàng hoàn");
      if (header.replacementSchedule() != null && !replacementInStore)
        throw ApiException.bad("Xác nhận hàng thay thế đã về kho hoặc chưa bàn giao cho shipper");
      releaseReplacementStock(id);
    } else if ("APPROVED".equals(header.status()) && "COMPLETED".equals(status)) {
      throw ApiException.bad("Shipper được phân công cần xác nhận đã giao hàng thay thế");
    } else if (!("REQUESTED".equals(header.status()) && "REJECTED".equals(status))) {
      throw ApiException.bad("Không thể chuyển trạng thái yêu cầu đổi hàng");
    }
    db.update("""
        UPDATE order_exchange SET status=?, decision_note=?, decided_by=?, decided_at=CURRENT_TIMESTAMP,
          rejected_return_pending=? WHERE id=?
        """, status, decisionNote, staff, "REJECTED".equals(status) && header.returnPickedUpAt() != null, id);
  }

  public ExchangeEvidence evidence(long id, long fileId, Long owner) {
    return db.query("""
        SELECT e.media_type,e.content FROM order_exchange_evidence e
        JOIN order_exchange x ON x.id=e.exchange_id JOIN shop_order o ON o.id=x.order_id
        WHERE e.exchange_id=? AND e.id=?
        """ + (owner == null ? "" : " AND o.user_id=?"),
        (rs, n) -> new ExchangeEvidence(rs.getString(1), rs.getBytes(2)),
        owner == null ? new Object[]{id, fileId} : new Object[]{id, fileId, owner})
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  private boolean hasLegacyReturn(long orderId) {
    return exists("SELECT EXISTS(SELECT 1 FROM order_return WHERE order_id=? AND status<>'REJECTED')", orderId);
  }

  private boolean exists(String sql, Object... args) {
    return Boolean.TRUE.equals(db.queryForObject(sql, Boolean.class, args));
  }

  private List<EligibleItem> heldItems(long orderId, OffsetDateTime deliveredAt) {
    return db.query("""
        WITH completed_lines AS (
          SELECT l.*,x.completed_at FROM order_exchange_line l
          JOIN order_exchange x ON x.id=l.exchange_id
          WHERE x.order_id=? AND x.status='COMPLETED'
        ), purchased AS (
          SELECT product_id,(ARRAY_AGG(product_name ORDER BY id))[1] AS product_name,SUM(quantity) AS quantity,MIN(unit_price) AS unit_price
          FROM order_item WHERE order_id=? GROUP BY product_id
        ), received AS (
          SELECT product_id,product_name,quantity,unit_price,NULL::bigint AS source_exchange_id,?::timestamptz AS received_at
          FROM purchased
          UNION ALL
          SELECT COALESCE(l.replacement_product_id,l.product_id),COALESCE(l.replacement_product_name,l.product_name),
            COALESCE(l.replacement_quantity,l.quantity),COALESCE(l.replacement_unit_price,p.unit_price),l.exchange_id,l.completed_at
          FROM completed_lines l LEFT JOIN purchased p USING(product_id)
          WHERE l.replacement_quantity IS DISTINCT FROM 0
          UNION ALL
          SELECT second_replacement_product_id,second_replacement_product_name,quantity,second_replacement_unit_price,exchange_id,completed_at
          FROM completed_lines WHERE second_replacement_product_id IS NOT NULL
        ), received_by_source AS (
          SELECT product_id,MIN(product_name) AS product_name,SUM(quantity) AS quantity,MIN(unit_price) AS unit_price,
            source_exchange_id,received_at
          FROM received GROUP BY product_id,source_exchange_id,received_at
        ), returned_by_source AS (
          SELECT product_id,source_exchange_id,SUM(quantity) AS quantity
          FROM completed_lines GROUP BY product_id,source_exchange_id
        )
        SELECT r.product_id,r.product_name,r.quantity-COALESCE(t.quantity,0),r.unit_price,r.source_exchange_id,r.received_at
        FROM received_by_source r LEFT JOIN returned_by_source t
          ON t.product_id=r.product_id AND t.source_exchange_id IS NOT DISTINCT FROM r.source_exchange_id
        WHERE r.quantity>COALESCE(t.quantity,0) ORDER BY r.source_exchange_id NULLS FIRST,r.product_id
        """, (rs, n) -> new EligibleItem(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getLong(4),
            rs.getObject(5, Long.class), deadlineFrom(rs.getObject(6, OffsetDateTime.class))), orderId, orderId, deliveredAt);
  }

  private Map<Long, Integer> replacementQuantities(long exchangeId) {
    var quantities = new TreeMap<Long, Integer>();
    for (var line : lines(exchangeId)) {
      if (line.outgoingQuantity() == 0) continue;
      long productId = line.replacementProductId() == null ? line.productId() : line.replacementProductId();
      quantities.merge(productId, line.outgoingQuantity(), Integer::sum);
      if (line.secondReplacementProductId() != null)
        quantities.merge(line.secondReplacementProductId(), line.quantity(), Integer::sum);
    }
    return quantities;
  }

  private List<Header> headers(String filter, Object... args) {
    return db.query(SELECT + filter, (rs, n) -> new Header(rs.getLong(1), rs.getLong(2),
        rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
        rs.getObject(7, OffsetDateTime.class), rs.getObject(8, OffsetDateTime.class),
        rs.getObject(9, OffsetDateTime.class), rs.getObject(10, Long.class), rs.getString(11),
        rs.getObject(12, LocalDate.class), rs.getObject(13) == null ? null
            : new ReplacementSchedule(rs.getLong(13), rs.getString(14), rs.getObject(19, LocalDate.class),
                rs.getObject(15, LocalDate.class), rs.getObject(16, LocalDate.class), rs.getString(17),
                rs.getObject(18, OffsetDateTime.class)), rs.getObject(20, Integer.class), rs.getBoolean(21), rs.getBoolean(22),
        rs.getString(23) == null ? null : new OrderContact(rs.getString(23), rs.getString(24), rs.getString(25)),
        rs.getString(26), rs.getString(27), rs.getString(28)), args);
  }

  private List<Line> lines(long exchange) {
    return db.query("""
        SELECT l.product_id,l.product_name,l.quantity,l.replacement_product_id,
          l.replacement_product_name,l.replacement_unit_price,l.second_replacement_product_id,
          l.second_replacement_product_name,l.second_replacement_unit_price,
          original.sku,original.image_url,replacement.sku,replacement.image_url,second.sku,second.image_url,
          l.source_exchange_id,l.replacement_quantity
        FROM order_exchange_line l
        LEFT JOIN product original ON original.id=l.product_id
        LEFT JOIN product replacement ON replacement.id=COALESCE(l.replacement_product_id,l.product_id)
          AND l.replacement_quantity IS DISTINCT FROM 0
        LEFT JOIN product second ON second.id=l.second_replacement_product_id
        WHERE l.exchange_id=? ORDER BY l.product_id,l.source_exchange_id NULLS FIRST
        """, (rs, n) -> new Line(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getObject(16, Long.class),
            rs.getObject(4, Long.class), rs.getString(5), rs.getObject(6, Long.class),
            rs.getObject(7, Long.class), rs.getString(8), rs.getObject(9, Long.class),
            new ProductImage(rs.getString(10), rs.getString(11)),
            Objects.equals(rs.getObject(17, Integer.class), 0) ? null : new ProductImage(rs.getString(12), rs.getString(13)),
            rs.getObject(7) == null ? null : new ProductImage(rs.getString(14), rs.getString(15)),
            rs.getObject(17, Integer.class)), exchange);
  }

  private List<Exchange> list(String filter, Object... args) {
    var today = LocalDate.now(PICKUP_ZONE);
    return headers(filter, args).stream().map(h -> new Exchange(h.id(), h.orderId(), h.status(), h.reason(),
        h.decisionNote(), h.completionNote(), h.requestedAt(), h.returnPickedUpAt(), h.returnInspectedAt(),
        h.returnShipperId(), h.returnShipperName(), h.pickupFromDate(), h.replacementSchedule(),
        "APPROVED".equals(h.status()) && h.returnInspectedAt() != null && h.replacementSchedule() == null
            ? h.replacementDefaultEta(today) : null, h.hasPickupPhoto(), h.hasDeliveryPhoto(), h.contact(), lines(h.id()), db.query("""
            SELECT id,media_type FROM order_exchange_evidence WHERE exchange_id=? ORDER BY id
            """, (rs, n) -> new Evidence(rs.getLong(1), rs.getString(2)), h.id()), h.rejectedReturnStatus(),
        h.pickupFailureNote(), h.replacementFailureNote())).toList();
  }
}
