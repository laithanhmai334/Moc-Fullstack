package vn.moc.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.moc.common.ApiException;

@Component
public class AuthAttemptLimiter {
  private final JdbcTemplate db;
  private final String trustedIpHeader;
  private final int loginLimit;
  private final int registerLimit;
  private final int guestOrderLimit;

  AuthAttemptLimiter(JdbcTemplate db,
      @Value("${moc.auth.trusted-ip-header:}") String trustedIpHeader,
      @Value("${moc.auth.login-ip-limit:150}") int loginLimit,
      @Value("${moc.auth.register-ip-limit:30}") int registerLimit,
      @Value("${moc.order.guest-ip-limit:60}") int guestOrderLimit) {
    this.db = db;
    this.trustedIpHeader = trustedIpHeader;
    this.loginLimit = loginLimit;
    this.registerLimit = registerLimit;
    this.guestOrderLimit = guestOrderLimit;
  }

  public void guestOrder(HttpServletRequest request) {
    consume("guest-order:" + AuthService.hash(clientIp(request)), guestOrderLimit);
  }

  void register(HttpServletRequest request) {
    consume("register:" + AuthService.hash(clientIp(request)), registerLimit);
  } 

  void passwordReset(HttpServletRequest request) {
    consume("password-reset:" + AuthService.hash(clientIp(request)), 20);
  }

  void login(HttpServletRequest request, String email) {
    consume("login-ip:" + AuthService.hash(clientIp(request)), loginLimit);
    consume(accountBucket(email), 10);
  }

  void successfulLogin(String email) {
    db.update("DELETE FROM auth_attempt_window WHERE bucket=?", accountBucket(email));
  }

  private String accountBucket(String email) {
    return "login-user:" + AuthService.hash(email.trim().toLowerCase(Locale.ROOT));
  }

  private String clientIp(HttpServletRequest request) {
    if (!trustedIpHeader.isBlank()) {
      String ip = request.getHeader(trustedIpHeader);
      if (ip != null && ip.matches("[0-9a-fA-F:.]{3,45}")) return ip;
    }
    return request.getRemoteAddr();
  }

  private void consume(String bucket, int limit) {
    int changed = db.update("""
        INSERT INTO auth_attempt_window(bucket,hits,expires_at) VALUES (?,1,CURRENT_TIMESTAMP+INTERVAL '10 minutes')
        ON CONFLICT (bucket) DO UPDATE SET
          hits=CASE WHEN auth_attempt_window.expires_at<=CURRENT_TIMESTAMP THEN 1 ELSE auth_attempt_window.hits+1 END,
          expires_at=CASE WHEN auth_attempt_window.expires_at<=CURRENT_TIMESTAMP THEN EXCLUDED.expires_at ELSE auth_attempt_window.expires_at END
        WHERE auth_attempt_window.expires_at<=CURRENT_TIMESTAMP OR auth_attempt_window.hits<?
        """, bucket, limit);
    if (changed == 0) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Quá nhiều lần thử. Vui lòng thử lại sau 10 phút.");
    }
  }

  @Scheduled(fixedDelay = 60_000)
  void clearExpired() {
    db.update("DELETE FROM auth_attempt_window WHERE expires_at<=CURRENT_TIMESTAMP");
  }
}
