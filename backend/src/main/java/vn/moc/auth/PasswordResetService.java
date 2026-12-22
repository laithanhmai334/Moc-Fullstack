package vn.moc.auth;

import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.moc.common.ApiException;

@Service
public class PasswordResetService {
  private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(PasswordResetService.class);
  private static final SecureRandom RANDOM = new SecureRandom();
  private final JdbcTemplate db;
  private final TransactionTemplate transactions;
  private final PasswordEncoder passwords;
  private final ObjectProvider<MailSender> mail;
  private final String from;
  private final URI origin;
  private final ThreadPoolExecutor deliveries = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
      new ArrayBlockingQueue<>(64), task -> new Thread(task, "moc-password-reset-mail"));

  public PasswordResetService(JdbcTemplate db, TransactionTemplate transactions, PasswordEncoder passwords,
      ObjectProvider<MailSender> mail, @Value("${moc.password-reset.from:}") String from,
      @Value("${moc.password-reset.origin:}") String origin, @Value("${spring.mail.host:}") String smtpHost) {
    this.db = db;
    this.transactions = transactions;
    this.passwords = passwords;
    this.mail = mail;
    this.from = from.strip();
    this.origin = smtpHost.isBlank() || this.from.isBlank() || origin.isBlank() ? null : validateOrigin(origin.strip());
  }

  private static URI validateOrigin(String value) {
    URI uri = URI.create(value);
    boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
    if ((!(local && "http".equals(uri.getScheme())) && !"https".equals(uri.getScheme()))
        || uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
        || !(uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
      throw new IllegalArgumentException("PASSWORD_RESET_ORIGIN phải là origin HTTPS của cửa hàng");
    }
    return uri;
  }

  public boolean enabled() {
    return origin != null && mail.getIfAvailable() != null;
  }

  public void request(String value) {
    if (!enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Khôi phục mật khẩu qua email chưa khả dụng");
    String email = value.strip().toLowerCase(Locale.ROOT);
    try {
      deliveries.execute(() -> sendReset(email));
    } catch (RejectedExecutionException overloaded) {
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Vui lòng thử lại sau");
    }
  }

  private void sendReset(String email) {
    byte[] random = new byte[32];
    RANDOM.nextBytes(random);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    String hash = AuthService.hash(token);
    try {
      int changed = db.update("""
          INSERT INTO customer_password_reset(user_id,token_hash,expires_at)
          SELECT id,?,statement_timestamp()+INTERVAL '30 minutes' FROM app_user
          WHERE email=? AND enabled AND role='CUSTOMER' FOR UPDATE
          ON CONFLICT (user_id) DO UPDATE SET token_hash=EXCLUDED.token_hash,
            created_at=EXCLUDED.created_at,expires_at=EXCLUDED.expires_at
          WHERE customer_password_reset.created_at<=statement_timestamp()-INTERVAL '5 minutes'
          """, hash, email);
      if (changed == 0) return;
      var message = new SimpleMailMessage();
      message.setFrom(from);
      message.setTo(email);
      message.setSubject("Đặt lại mật khẩu Mộc");
      message.setText("Đường dẫn đặt lại mật khẩu có hiệu lực 30 phút và dùng một lần.\n\n"
          + origin.resolve("/reset-password#token=" + token)
          + "\n\nNếu bạn không gửi yêu cầu này, hãy bỏ qua email.");
      mail.getObject().send(message);
    } catch (RuntimeException error) {
      LOG.warn("Không thể gửi email khôi phục mật khẩu ({})", error.getClass().getSimpleName());
      try {
        db.update("DELETE FROM customer_password_reset WHERE token_hash=?", hash);
      } catch (RuntimeException cleanupError) {
        LOG.warn("Không thể xóa mã khôi phục chưa gửi ({})", cleanupError.getClass().getSimpleName());
      }
    }
  }

  public void confirm(String token, String password) {
    if (password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw ApiException.bad("Mật khẩu tối đa 72 byte UTF-8");
    String hash = AuthService.hash(token);
    var ids = db.queryForList("""
        SELECT user_id FROM customer_password_reset WHERE token_hash=? AND expires_at>statement_timestamp()
        """, Long.class, hash);
    if (ids.isEmpty()) throw invalidToken();
    long userId = ids.get(0);
    String passwordHash = passwords.encode(password);
    transactions.executeWithoutResult(status -> {
      var account = db.queryForList("SELECT id FROM app_user WHERE id=? AND enabled AND role='CUSTOMER' FOR UPDATE",
          Long.class, userId);
      if (account.isEmpty() || db.update("""
          DELETE FROM customer_password_reset WHERE user_id=? AND token_hash=? AND expires_at>statement_timestamp()
          """, userId, hash) != 1) throw invalidToken();
      db.update("UPDATE app_user SET password_hash=? WHERE id=?", passwordHash, userId);
      db.update("DELETE FROM auth_session WHERE user_id=?", userId);
    });
  }

  private ApiException invalidToken() {
    return ApiException.bad("Liên kết khôi phục đã hết hạn hoặc không hợp lệ");
  }

  @Scheduled(fixedDelay = 3_600_000)
  void clearExpired() {
    db.update("DELETE FROM customer_password_reset WHERE expires_at<=statement_timestamp()");
  }

  @PreDestroy
  void stopMailQueue() {
    deliveries.shutdownNow();
  }
}
