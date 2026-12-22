package vn.moc.order;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import vn.moc.delivery.CodHandoverService;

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
    String cancellationReason, String refundStatus, ActionStatus actionStatus,
    CodHandoverService.Status codHandoverStatus, String stockReturnStatus, String paymentReviewStatus,
    String deliveryStatus, String disputeStatus) {
  public enum ActionStatus {
    STORE_PROCESSING, REPLACEMENT_ASSIGNMENT, REASSIGNMENT, PICKUP_ASSIGNMENT,
    COD_TRANSFERRING, COD_AWAITING_RECONCILIATION, STOCK_RETURN, DISPUTE_REVIEW, PAYMENT_DISPUTE
  }

  public record Item(long productId, String productName, long unitPrice, int quantity,
      String sku, String imageUrl, Integer returnedGood) {
    public Item(long productId, String productName, long unitPrice, int quantity) {
      this(productId, productName, unitPrice, quantity, null, null, null);
    }
  }
}
