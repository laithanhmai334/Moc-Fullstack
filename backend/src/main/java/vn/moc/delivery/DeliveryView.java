package vn.moc.delivery;

import java.time.OffsetDateTime;
import java.util.List;
import vn.moc.order.OrderView;

public record DeliveryView(
    long orderId, String orderStatus, String recipient, String phone, String address,
    long total, String paymentMethod, String paymentStatus, Long shipperId,
    String shipperName, String status, OffsetDateTime assignedAt, OffsetDateTime startedAt,
    OffsetDateTime completedAt, String failureReason, String note, long codCollected,
    boolean hasPhoto, List<Event> events,
    java.time.LocalDate etaFrom, java.time.LocalDate promisedDate, java.time.LocalDate revisedEta,
    DeliveryService.FailureKind failureKind, java.time.LocalDate redeliveryDate,
    List<OrderView.Item> items, CodHandoverService.Status codHandoverStatus, String custody, long parcelRevision, OffsetDateTime dueAt, int alertStage, boolean explained, boolean released, boolean accepted) {
  public record Event(String action, String note, OffsetDateTime createdAt) {}

  DeliveryView withItems(List<OrderView.Item> items) {
    return new DeliveryView(orderId, orderStatus, recipient, phone, address, total, paymentMethod,
        paymentStatus, shipperId, shipperName, status, assignedAt, startedAt, completedAt,
        failureReason, note, codCollected, hasPhoto, events, etaFrom, promisedDate, revisedEta,
        failureKind, redeliveryDate, items, codHandoverStatus, custody, parcelRevision, dueAt, alertStage, explained, released, accepted);
  }
}
