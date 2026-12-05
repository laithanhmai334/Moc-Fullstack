package vn.moc.auth;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.moc.common.ApiException;

class AdminMfaTest {
  private static final String TEST_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

  @Test
  void followsRfcVectorAndRejectsReplayedCode() {
    byte[] secret = AdminMfa.decode(TEST_SECRET);
    assertThat(new String(AdminMfa.code(secret, 59 / 30), StandardCharsets.US_ASCII)).isEqualTo("287082");
    var db = mock(JdbcTemplate.class);
    var mfa = new AdminMfa(db, new ObjectMapper(), true, "{\"admin@test.local\":\"" + TEST_SECRET + "\"}");
    var admin = new CurrentUser(5, "admin@test.local", "Test Admin", "ADMIN");
    long step = Instant.now().getEpochSecond() / 30;
    var code = new String(AdminMfa.code(secret, step), StandardCharsets.US_ASCII);
    when(db.update(anyString(), eq(step), eq(admin.id()), eq(step))).thenReturn(1, 0);
    assertThatThrownBy(() -> mfa.verify(admin, null)).isInstanceOfSatisfying(ApiException.class,
        error -> assertThat(error.status).isEqualTo(HttpStatus.PRECONDITION_REQUIRED));
    assertThat(mfa.verify(admin, code)).isTrue();
    assertThatThrownBy(() -> mfa.verify(admin, code)).isInstanceOfSatisfying(ApiException.class,
        error -> assertThat(error.status).isEqualTo(HttpStatus.UNAUTHORIZED));
  }
}
