package vn.moc.auth;

import java.security.*;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import vn.moc.common.ApiException;

@Service
public class AuthService {
  private final AuthRepository repo;
  private final PasswordEncoder passwords;
  private final AuthJwt jwt;
  private final String dummyHash;

  public AuthService(AuthRepository repo, PasswordEncoder passwords, AuthJwt jwt) {
    this.repo = repo;
    this.passwords = passwords;
    this.jwt = jwt;
    this.dummyHash = passwords.encode(UUID.randomUUID().toString());
  }

  public CurrentUser register(String email, String password, String name) {
    if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
      throw ApiException.bad("Mật khẩu tối đa 72 byte UTF-8");
    email = email.trim().toLowerCase(Locale.ROOT);
    if (repo.byEmail(email).isPresent())
      throw new ApiException(org.springframework.http.HttpStatus.CONFLICT, "Email đã được sử dụng");
    return repo.create(email, passwords.encode(password), name.trim());
  }

  public AuthRepository.Account login(String email, String password) {
    var a = repo.byEmail(email.trim().toLowerCase(Locale.ROOT));
    boolean valid = password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72
        && passwords.matches(password, a.map(AuthRepository.Account::hash).orElse(dummyHash));
    if (!valid || a.isEmpty())
      throw new ApiException(
          org.springframework.http.HttpStatus.UNAUTHORIZED, "Email hoặc mật khẩu không đúng");
    var account = a.orElseThrow();
    if (!account.enabled())
      throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "Tài khoản đã bị khóa");
    return account;
  }

  public String issue(CurrentUser user, boolean mfaVerified, String verifiedHash) {
    Instant issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    Instant expiresAt = issuedAt.plus(AuthJwt.LIFETIME);
    String token = jwt.issue(user, issuedAt, expiresAt);
    repo.session(hash(token), user.id(), mfaVerified, expiresAt.atOffset(ZoneOffset.UTC), verifiedHash);
    return token;
  }

  Optional<AuthRepository.SessionUser> resolve(String token) {
    return jwt.verifiedSubject(token)
        .flatMap(subject -> repo.resolve(hash(token))
            .filter(session -> subject.equals(Long.toString(session.user().id()))));
  }

  public static String hash(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
