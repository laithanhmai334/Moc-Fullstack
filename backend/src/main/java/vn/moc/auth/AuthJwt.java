package vn.moc.auth;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
final class AuthJwt {
  static final Duration LIFETIME = Duration.ofDays(7);
  private static final String ISSUER = "moc-api";
  private static final String AUDIENCE = "moc-web";

  private final JwtEncoder encoder;
  private final JwtDecoder decoder;

  AuthJwt(@Value("${moc.auth.jwt-secret}") String secret, Environment environment) {
    var key = new SecretKeySpec(signingKey(secret, environment.acceptsProfiles(Profiles.of("production"))),
        "HmacSHA256");
    encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
    var nimbusDecoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    nimbusDecoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefaultWithIssuer(ISSUER),
        new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, aud -> aud != null && aud.contains(AUDIENCE)),
        new JwtClaimValidator<Instant>(JwtClaimNames.EXP, exp -> exp != null && exp.isAfter(Instant.now()))));
    decoder = nimbusDecoder;
  }

  String issue(CurrentUser user, Instant issuedAt, Instant expiresAt) {
    var claims = JwtClaimsSet.builder()
        .issuer(ISSUER)
        .audience(List.of(AUDIENCE))
        .subject(Long.toString(user.id()))
        .id(UUID.randomUUID().toString())
        .issuedAt(issuedAt)
        .expiresAt(expiresAt)
        .claim("role", user.role())
        .build();
    var header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
    return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }

  Optional<String> verifiedSubject(String token) {
    if (token.length() > 1024) return Optional.empty();
    try {
      return Optional.ofNullable(decoder.decode(token).getSubject());
    } catch (JwtException e) {
      return Optional.empty();
    }
  }

  private static byte[] signingKey(String secret, boolean production) {
    if (secret.isBlank()) {
      if (production) throw new IllegalStateException("Production requires AUTH_JWT_SECRET");
      byte[] key = new byte[32];
      new SecureRandom().nextBytes(key);
      return key;
    }

    byte[] key;
    try {
      key = Base64.getDecoder().decode(secret);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("AUTH_JWT_SECRET must be Base64-encoded");
    }
    if (key.length < 32) throw new IllegalStateException("AUTH_JWT_SECRET must contain at least 32 bytes");
    return key;
  }
}
