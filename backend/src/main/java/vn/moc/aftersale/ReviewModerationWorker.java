package vn.moc.aftersale;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.moc.aftersale.ReviewModeration.Decision;

@Component
public class ReviewModerationWorker {
  private static final Logger log = LoggerFactory.getLogger(ReviewModerationWorker.class);
  private static final int[] RETRY_MINUTES = {1, 3, 5, 10};

  private record Job(long orderId, long productId, String content, int attempt) {}

  private final JdbcTemplate db;
  private final ReviewModeration moderation;
  private final AtomicBoolean busy = new AtomicBoolean();
  // The shared scheduler has one thread. A slow provider must not hold up payment jobs.
  private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
    var thread = new Thread(task, "review-moderation");
    thread.setDaemon(true);
    return thread;
  });

  public ReviewModerationWorker(JdbcTemplate db, ReviewModeration moderation) {
    this.db = db;
    this.moderation = moderation;
  }

  @Scheduled(fixedDelayString = "${moc.review-moderation.job-delay-ms:5000}",
      initialDelayString = "${moc.review-moderation.initial-delay-ms:5000}")
  void poll() {
    if (!busy.compareAndSet(false, true)) return;
    executor.execute(() -> {
      try {
        while (!Thread.currentThread().isInterrupted() && runNext()) { }
      } catch (RuntimeException failure) {
        log.warn("Review moderation interrupted ({})", failure.getClass().getSimpleName());
      } finally {
        busy.set(false);
      }
    });
  }

  @PreDestroy
  void stop() {
    executor.shutdownNow();
  }

  /** Checks one due review. Returns false when none is due. */
  public boolean runNext() {
    // The claim is a lease longer than the request timeout, so an interrupted check runs again.
    var jobs = db.query("""
        UPDATE verified_order_review SET moderation_attempts=moderation_attempts+1,
          moderation_next_at=CURRENT_TIMESTAMP+INTERVAL '1 minute'
        WHERE (order_id,product_id) = (
          SELECT order_id,product_id FROM verified_order_review
          WHERE moderation_status='PENDING' AND moderation_next_at<=CURRENT_TIMESTAMP
          ORDER BY moderation_next_at LIMIT 1 FOR UPDATE SKIP LOCKED
        ) RETURNING order_id,product_id,content,moderation_attempts
        """, (rs, n) -> new Job(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4)));
    if (jobs.isEmpty()) return false;
    var job = jobs.get(0);
    var decision = moderation.assess(job.content());
    if (decision == Decision.PENDING && job.attempt() <= RETRY_MINUTES.length) {
      db.update("""
          UPDATE verified_order_review SET moderation_next_at=CURRENT_TIMESTAMP+?*INTERVAL '1 minute'
          WHERE order_id=? AND product_id=? AND moderation_status='PENDING' AND moderation_attempts=?
          """, RETRY_MINUTES[job.attempt() - 1], job.orderId(), job.productId(), job.attempt());
      return true;
    }
    if (decision == Decision.PENDING) decision = Decision.CHECK_UNAVAILABLE;
    // A staff decision made during the check takes precedence.
    int saved = db.update("""
        UPDATE verified_order_review SET visible=?,moderation_status=?
        WHERE order_id=? AND product_id=? AND moderation_status='PENDING' AND moderation_attempts=?
        """, decision == Decision.AUTO_APPROVED, decision.name(), job.orderId(), job.productId(), job.attempt());
    if (saved == 1 && decision == Decision.CHECK_UNAVAILABLE)
      log.warn("Review of product {} in order {} needs a staff decision after {} automatic check(s)",
          job.productId(), job.orderId(), job.attempt());
    return true;
  }
}
