package vn.moc.order;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record OrderView(
    long id,
    String recipient,
    String phone,
    String address,
    long total,
    String status,
    OffsetDateTime createdAt,
    List<Item> items,
    PaymentView payment,
    OffsetDateTime customerReceivedAt, OffsetDateTime receiveDeadline, boolean receivedAutomatically,
    OffsetDateTime paymentExpiresAt, LocalDate redeliveryDate, boolean deliveryReassigned,
    String cancellationReason, String refundStatus) {
  public record Item(long productId, String productName, long unitPrice, int quantity,
      String sku, String imageUrl) {
    public Item(long productId, String productName, long unitPrice, int quantity) {
      this(productId, productName, unitPrice, quantity, null, null);
    }
  }
}
