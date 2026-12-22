package vn.moc.order;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.catalog.*;
import vn.moc.common.ApiException;

@Service
public class OrderService {
  private final OrderRepository orders;
  private final ProductRepository products;
  private final BankPaymentService payments;
  private final SepayService sepay;
  private final org.springframework.jdbc.core.JdbcTemplate db;

  private final vn.moc.delivery.DeliveryPromiseService promises;
  private final int paymentHoldMinutes;

  public OrderService(OrderRepository orders, ProductRepository products, BankPaymentService payments, SepayService sepay, org.springframework.jdbc.core.JdbcTemplate db, vn.moc.delivery.DeliveryPromiseService promises,
      @Value("${moc.order.online-hold-minutes:30}") int paymentHoldMinutes) {
    if (paymentHoldMinutes < 1) throw new IllegalArgumentException("Online payment hold must be positive");
    this.paymentHoldMinutes = paymentHoldMinutes;
    this.promises = promises;
    this.orders = orders;
    this.products = products;
    this.payments = payments;
    this.sepay = sepay;
    this.db = db;
  }

  @Transactional
  public OrderView place(long user, OrderInput input) {
    orders.lockUser(user);
    var prior = orders.prior(user, input.requestKey().toString());
    if (prior.isPresent()) return orders.get(prior.get(), user);
    return placeNew(user, null, input);
  }

  @Transactional
  public OrderView placeGuest(String tokenHash, OrderInput input) {
    orders.lockGuestRequest(tokenHash);
    var prior = orders.priorGuest(tokenHash, input.requestKey().toString());
    if (prior.isPresent()) return orders.getGuest(prior.get(), tokenHash);
    return placeNew(null, tokenHash, input);
  }

  private OrderView placeNew(Long user, String tokenHash, OrderInput input) {
    payments.validateMethod(input.paymentMethod());
    FaultPolicy.checkPayment(db, user, input.paymentMethod());
    if (user == null && input.lateVoucherOrderId() != null) {
      throw ApiException.bad("Vui lòng đăng nhập để dùng voucher giao trễ");
    }
    var quote = calculate(input.items(), input.deliveryZone(), input.lateVoucherOrderId(), input.promoCode(), true);
    if (input.expectedTotal() != null && input.expectedTotal() != quote.total()) {
      throw new ApiException(HttpStatus.CONFLICT, "Tổng tiền đã thay đổi. Vui lòng kiểm tra lại đơn hàng");
    }
    long id = orders.create(user, tokenHash, input, quote.total());
    if (input.promoCode()!=null && !input.promoCode().isBlank())
      db.update("UPDATE shop_order SET promo_code=?,promo_discount=? WHERE id=?",
          input.promoCode().trim().toUpperCase(Locale.ROOT),quote.discount(),id);
    promises.create(id, input.deliveryZone());
    if (input.lateVoucherOrderId() != null) promises.redeem(input.lateVoucherOrderId(), user, id);
    payments.create(id, input.paymentMethod());
    if ("SEPAY".equals(input.paymentMethod())) {
      db.update("UPDATE shop_order SET payment_expires_at=CURRENT_TIMESTAMP+(? * INTERVAL '1 minute') WHERE id=?",
          paymentHoldMinutes, id);
    }
    for (var item : quote.items()) {
      orders.line(id, item.productId(), item.productName(), item.unitPrice(), item.quantity());
      vn.moc.admin.Inventory.take(db,item.productId(),item.quantity(),id,null);
    }
    return orders.get(id, user);
  }

  public record Quote(List<OrderView.Item> items, long subtotal, long discount, long total, int minDays, int maxDays) {}

  @Transactional(readOnly = true)
  public Quote quote(Long user, OrderInput.QuoteRequest input) {
    payments.validateMethod(input.paymentMethod());
    FaultPolicy.checkPayment(db, user, input.paymentMethod());
    if (input.lateVoucherOrderId() != null && (user == null || !promises.available(input.lateVoucherOrderId(), user))) {
      throw ApiException.bad("Voucher không khả dụng. Vui lòng chọn lại voucher");
    }
    return calculate(input.items(), input.deliveryZone(), input.lateVoucherOrderId(), input.promoCode(), false);
  }

  private Quote calculate(List<OrderInput.Line> lines, String zone, Long voucher, String promoCode, boolean lock) {
    var quantities = new TreeMap<Long, Integer>();
    for (var line : lines) quantities.merge(line.productId(), line.quantity(), Integer::sum);
    // The bulk query locks product rows in ID order during placement.
    var productsById = products.available(List.copyOf(quantities.keySet()), lock).stream()
        .collect(Collectors.toMap(ProductRepository.Availability::id, Function.identity()));
    var items = new ArrayList<OrderView.Item>();
    long subtotal = 0;
    for (var line : quantities.entrySet()) {
      var product = productsById.get(line.getKey());
      if (product == null) throw ApiException.bad("Giỏ hàng có sản phẩm không còn bán");
      int quantity = line.getValue();
      if (quantity > 99 || product.stock() < quantity)
        throw ApiException.bad("Không đủ tồn kho: " + product.name());
      subtotal += product.price() * quantity;
      items.add(new OrderView.Item(product.id(), product.name(), product.price(), quantity));
    }
    if (voucher != null && subtotal < 50_000)
      throw ApiException.bad("Đơn dùng voucher giao trễ cần tối thiểu 50.000 đồng");
    long discount = voucher == null ? 0 : vn.moc.delivery.DeliveryPromiseService.DISCOUNT;
    if (promoCode!=null && !promoCode.isBlank()) {
      if (voucher!=null) throw ApiException.bad("Chỉ áp dụng một mã hoặc voucher cho mỗi đơn");
      discount=vn.moc.admin.PromotionController.discount(db,promoCode,subtotal,lock);
    }
    var estimate = promises.estimate(zone);
    return new Quote(items, subtotal, discount, subtotal - discount, estimate.minDays(), estimate.maxDays());
  }

  @Transactional
  public OrderView advance(long id, String next) {
    return advance(id, next, false, null);
  }

  @Transactional
  public OrderView advance(long id, String next, boolean resolvingPayment, Long actor) {
    orders.lockOrder(id);
    var current = orders.get(id, null);
    if (!resolvingPayment && Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS (SELECT 1 FROM order_dispute WHERE order_id=? AND kind='PAYMENT' AND state='OPEN')
        """, Boolean.class, id))) throw ApiException.bad("Admin cần duyệt yêu cầu đối chiếu thanh toán");
    if (Set.of("SHIPPING", "DELIVERED").contains(next)
        && db.queryForObject("SELECT COUNT(*) FROM order_delivery WHERE order_id=?", Integer.class, id) > 0) {
      throw ApiException.bad("Đơn đã phân công shipper. Vui lòng cập nhật qua chức năng giao hàng");
    }
    if (!current.payment().method().equals("COD")
        && !current.payment().status().equals("PAID"))
      throw ApiException.bad("Cần xác nhận đã nhận tiền trước khi xử lý đơn thanh toán trực tuyến");
    if (current.payment().method().equals("SEPAY")) sepay.assertNoReview(id);
    String allowed =
        switch (current.status()) {
          case "PENDING" -> "CONFIRMED";
          case "CONFIRMED" -> "SHIPPING";
          case "SHIPPING" -> "DELIVERED";
          default -> "";
        };
    if (!allowed.equals(next)) throw ApiException.bad("Chuyển trạng thái không hợp lệ");
    if (!orders.transition(id, current.status(), next))
      throw ApiException.bad("Đơn hàng vừa được cập nhật, vui lòng tải lại");
    if ("CONFIRMED".equals(next) && actor != null)
      vn.moc.admin.StaffActivity.log(db,actor,"CONFIRM",id,resolvingPayment ? "Duyệt đối chiếu thanh toán" : "");
    if (next.equals("DELIVERED")) {
      promises.attempt(id, "DELIVERED", "Admin xác nhận đã giao");
      payments.codDelivered(id);
      db.update("UPDATE shop_order SET delivered_at=CURRENT_TIMESTAMP WHERE id=?",id);
    }
    return orders.get(id, null);
  }
}
