package vn.moc.auth;

import static org.assertj.core.api.Assertions.*;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AuthJwtTest {
  private final CurrentUser user = new CurrentUser(42, "synthetic@example.test", "Synthetic", "CUSTOMER");
  private final AuthJwt jwt = new AuthJwt("", new MockEnvironment());

  @Test
  void verifiesTokensWithItsSigningKeyOnly() {
    Instant now = Instant.now();
    String token = jwt.issue(user, now, now.plus(AuthJwt.LIFETIME));
    var otherSigner = new AuthJwt("", new MockEnvironment());

    assertThat(jwt.verifiedSubject(token)).contains("42");
    assertThat(otherSigner.verifiedSubject(token)).isEmpty();
  }

  @Test
  void rejectsTokensPastTheirExpiration() {
    Instant expiry = Instant.now().minusSeconds(10);
    String token = jwt.issue(user, expiry.minus(AuthJwt.LIFETIME), expiry);

    assertThat(jwt.verifiedSubject(token)).isEmpty();
  }

  @Test
  void requiresAnExplicitSigningKeyInProduction() {
    var production = new MockEnvironment();
    production.setActiveProfiles("production");

    assertThatThrownBy(() -> new AuthJwt("", production))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Production requires AUTH_JWT_SECRET");
  }
}
