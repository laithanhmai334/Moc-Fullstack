package vn.moc.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class OrderExpiryWorker {
  private static final Logger log = LoggerFactory.getLogger(OrderExpiryWorker.class);
  private final JdbcTemplate db;
  private final OrderCancellationService cancellations;

  OrderExpiryWorker(JdbcTemplate db, OrderCancellationService cancellations) {
    this.db = db;
    this.cancellations = cancellations;
  }

  @Scheduled(fixedDelayString = "${moc.order.expiry-poll-ms:60000}")
  void expireUnpaid() {
    var ids = db.query("SELECT o.id FROM shop_order o WHERE " + OrderCancellationService.EXPIRED_UNPAID
        + " ORDER BY o.payment_expires_at,o.id LIMIT 100", (row, n) -> row.getLong(1));
    for (long id : ids) {
      try {
        cancellations.expire(id);
      } catch (RuntimeException error) {
        log.warn("Unable to expire unpaid order {}", id, error);
      }
    }
  }
}
