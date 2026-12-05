package vn.moc.auth;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vn.moc.common.ApiException;

@Component
class AdminMfa {
  private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private final JdbcTemplate db;
  private final boolean required;
  private final Map<String, byte[]> secrets;

  AdminMfa(JdbcTemplate db, ObjectMapper mapper,
      @Value("${moc.auth.admin-mfa-required:false}") boolean required,
      @Value("${moc.auth.admin-totp-secrets:}") String configuredSecrets) {
    this.db = db;
    this.required = required;
    var entries = new HashMap<String, byte[]>();
    if (!configuredSecrets.isBlank()) {
      try {
        Map<String, String> configured = mapper.readValue(configuredSecrets, new TypeReference<>() {});
        configured.forEach((email, secret) -> entries.put(email.trim().toLowerCase(Locale.ROOT), decode(secret)));
      } catch (Exception ignored) {
        throw new IllegalStateException("ADMIN_TOTP_SECRETS must map admin emails to 32-character Base32 secrets");
      }
    }
    if (required && entries.isEmpty()) throw new IllegalStateException("Production requires ADMIN_TOTP_SECRETS");
    secrets = Map.copyOf(entries);
  }

  boolean needsVerification(CurrentUser user) {
    return "ADMIN".equals(user.role()) && (required || secrets.containsKey(user.email().toLowerCase(Locale.ROOT)));
  }

  boolean verify(CurrentUser user, String otp) {
    if (!needsVerification(user)) return false;
    byte[] secret = secrets.get(user.email().toLowerCase(Locale.ROOT));
    if (secret == null) {
      throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Tài khoản quản trị chưa được cấu hình xác thực hai bước");
    }
    if (otp == null || otp.isBlank()) {
      throw new ApiException(HttpStatus.PRECONDITION_REQUIRED, "Nhập mã xác thực từ ứng dụng của bạn");
    }
    byte[] supplied = otp.getBytes(StandardCharsets.US_ASCII);
    long currentStep = Instant.now().getEpochSecond() / 30;
    for (long step = currentStep + 1; step >= currentStep - 1; step--) {
      if (MessageDigest.isEqual(supplied, code(secret, step)) && db.update("""
          UPDATE app_user SET admin_totp_last_step=? WHERE id=? AND role='ADMIN'
          AND (admin_totp_last_step IS NULL OR admin_totp_last_step<?)
          """, step, user.id(), step) == 1) return true;
    }
    throw new ApiException(HttpStatus.UNAUTHORIZED, "Mã xác thực sai, hết hạn hoặc đã được sử dụng");
  }

  static byte[] code(byte[] secret, long step) {
    try {
      var mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(secret, "HmacSHA1"));
      byte[] digest = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(step).array());
      int offset = digest[digest.length - 1] & 15;
      int value = (ByteBuffer.wrap(digest).getInt(offset) & Integer.MAX_VALUE) % 1_000_000;
      return String.format(Locale.ROOT, "%06d", value).getBytes(StandardCharsets.US_ASCII);
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException("TOTP algorithm unavailable", error);
    }
  }

  static byte[] decode(String secret) {
    String value = secret.toUpperCase(Locale.ROOT);
    if (!value.matches("[A-Z2-7]{32}")) throw new IllegalArgumentException("Invalid Base32 secret");
    var decoded = new byte[20];
    int buffer = 0, bits = 0, index = 0;
    for (char character : value.toCharArray()) {
      buffer = (buffer << 5) | BASE32.indexOf(character);
      bits += 5;
      if (bits >= 8) {
        bits -= 8;
        decoded[index++] = (byte) (buffer >>> bits);
      }
    }
    return decoded;
  }
}
