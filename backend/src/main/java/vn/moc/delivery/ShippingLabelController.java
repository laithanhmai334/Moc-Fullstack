package vn.moc.delivery;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import vn.moc.aftersale.ExchangeService;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.OrderContact;
import vn.moc.order.OrderRepository;
import vn.moc.order.OrderView;

@RestController
public class ShippingLabelController {
  private final ShippingLabel labels;
  private final ExchangeService exchanges;
  private final OrderRepository orders;

  public ShippingLabelController(ShippingLabel labels, ExchangeService exchanges, OrderRepository orders) {
    this.labels = labels;
    this.exchanges = exchanges;
    this.orders = orders;
  }

  @GetMapping("/api/admin/orders/{id}/shipping-label")
  ResponseEntity<byte[]> outbound(@PathVariable long id) {
    var order = orders.get(id, null);
    if (!Set.of("CONFIRMED", "SHIPPING", "DELIVERED").contains(order.status()))
      throw ApiException.bad("Chỉ có thể tải mã vận đơn cho đơn hàng đã được xác nhận");
    var items = order.items().stream()
        .map(item -> new ShippingLabel.ParcelItem(item.productName(), item.quantity())).toList();
    return label(order, ShippingLabel.Direction.OUTBOUND, id, items, null);
  }

  @GetMapping("/api/exchanges/{id}/return-label")
  ResponseEntity<byte[]> returnLabel(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    var reference = exchanges.shippingLabel(id, user.id());
    var items = reference.lines().stream()
        .map(item -> new ShippingLabel.ParcelItem(item.productName(), item.quantity())).toList();
    return label(reference.order(), ShippingLabel.Direction.RETURN, reference.exchangeId(), items, reference.contact());
  }

  @GetMapping("/api/admin/exchanges/{id}/replacement-label")
  ResponseEntity<byte[]> replacement(@PathVariable long id) {
    var reference = exchanges.shippingLabel(id, null);
    var items = new ArrayList<ShippingLabel.ParcelItem>();
    for (var line : reference.lines()) {
      if (line.outgoingQuantity() == 0) continue;
      String name = line.replacementProductName() == null ? line.productName() : line.replacementProductName();
      items.add(new ShippingLabel.ParcelItem(name, line.outgoingQuantity()));
      if (line.secondReplacementProductName() != null)
        items.add(new ShippingLabel.ParcelItem(line.secondReplacementProductName(), line.quantity()));
    }
    return label(reference.order(), ShippingLabel.Direction.REPLACEMENT, reference.exchangeId(), items, reference.contact());
  }

  private ResponseEntity<byte[]> label(OrderView order, ShippingLabel.Direction direction, long referenceId,
      List<ShippingLabel.ParcelItem> items, OrderContact contact) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
        .headers(headers -> headers.setContentDisposition(ContentDisposition.attachment()
            .filename(direction.code(referenceId) + ".pdf").build()))
        .header("X-Content-Type-Options", "nosniff")
        .cacheControl(CacheControl.noStore()).body(labels.render(order, direction, referenceId, items, contact));
  }
}
