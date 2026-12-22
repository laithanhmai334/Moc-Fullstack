package vn.moc.order;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SepayVaRefunds {
  private final SepayVaConfig config;
  private final SepayVaApi api;
  private final SepayVaStore store;

  public SepayVaRefunds(SepayVaConfig config, SepayVaApi api, SepayVaStore store) {
    this.config = config;
    this.api = api;
    this.store = store;
  }

  void enqueue(long orderId) {
    store.db.update("""
        INSERT INTO sepay_va_refund(transaction_id,order_id,amount,idempotency_key,status,next_check)
        SELECT transaction_id,order_id,amount,'moc-delivery-refund-' || transaction_id,'NEW',CURRENT_TIMESTAMP
        FROM sepay_va_receipt WHERE order_id=?
          AND NOT EXISTS (SELECT 1 FROM sepay_external_refund e WHERE e.order_id=sepay_va_receipt.order_id)
        ON CONFLICT (transaction_id) DO NOTHING
        """, orderId);
  }

  private record Refund(String transactionId, long orderId, long amount, String key,
      String refundId, String bankId, String remoteId, OffsetDateTime nextCheck) {}

  @Scheduled(fixedDelayString="${moc.sepay-va.job-delay-ms:3000}",
      initialDelayString="${moc.sepay-va.initial-delay-ms:0}")
  public void tick() {
    if (!config.enabled) return;
    var ids = store.db.queryForList("""
        SELECT transaction_id FROM sepay_va_refund
        WHERE next_check<=CURRENT_TIMESTAMP AND status IN ('NEW','pending')
        ORDER BY next_check,transaction_id LIMIT 20
        """, String.class);
    for (String id : ids) {
      var claimed = store.db.query("""
          UPDATE sepay_va_refund r SET next_check=CURRENT_TIMESTAMP+INTERVAL '1 minute'
          FROM sepay_va_order v WHERE r.order_id=v.order_id AND r.transaction_id=?
            AND r.next_check<=CURRENT_TIMESTAMP AND r.status IN ('NEW','pending')
          RETURNING r.transaction_id,r.order_id,r.amount,r.idempotency_key,r.refund_id,v.bank_id,v.remote_id,r.next_check
          """, (rs, n) -> new Refund(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getString(4),
              rs.getString(5), rs.getString(6), rs.getString(7), rs.getObject(8, OffsetDateTime.class)), id);
      if (!claimed.isEmpty()) process(claimed.get(0));
    }
  }

  private void process(Refund refund) {
    String state;
    String providerId = refund.refundId();
    try {
      var response = providerId == null
          ? api.call("POST", "/transactions/" + refund.transactionId() + "/refund",
              Map.of("refund_amount", refund.amount()), refund.key())
          : api.call("GET", "/bank-accounts/" + refund.bankId() + "/refunds/" + providerId, null, null);
      var data = response.path("data");
      String returnedId = data.path("refund_id").asText();
      state = data.path("status").asText();
      if (!returnedId.matches("[A-Za-z0-9_-]{1,100}")
          || (providerId != null && !providerId.equals(returnedId))
          || !refund.transactionId().equals(data.path("transaction_id").asText())
          || !refund.remoteId().equals(data.path("order_id").asText())
          || !"VND".equals(data.path("currency").asText())
          || refund.amount() != SepayVaApi.amount(data, "amount")
          || !Set.of("pending", "succeeded", "failed", "rejected").contains(state)) {
        throw new IllegalStateException("Invalid SePay refund response");
      }
      providerId = returnedId;
    } catch (SepayVaApi.Failure failure) {
      if (!Set.of(400, 401, 403, 404, 409, 422).contains(failure.status)) return;
      state = "REVIEW";
    } catch (RuntimeException error) {
      // Retry with the same key if the provider may have received the request.
      return;
    }
    save(refund, state, providerId);
  }

  private void save(Refund refund, String state, String providerId) {
    store.tx.executeWithoutResult(tx -> {
      store.db.queryForObject("SELECT id FROM shop_order WHERE id=? FOR UPDATE", Long.class, refund.orderId());
      int changed = store.db.update("""
          UPDATE sepay_va_refund SET status=?,refund_id=?
          WHERE transaction_id=? AND status IN ('NEW','pending') AND next_check=?
          """, state, providerId, refund.transactionId(), refund.nextCheck());
      if (changed == 1 && "succeeded".equals(state)) {
        store.db.update("UPDATE sepay_va_order SET refunded_amount=refunded_amount+? WHERE order_id=?",
            refund.amount(), refund.orderId());
      }
    });
  }
}
