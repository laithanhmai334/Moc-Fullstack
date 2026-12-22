package vn.moc.auth;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
  private final AuthService service;
  private final AuthRepository repo;
  private final boolean secure;
  private final AuthAttemptLimiter limiter;
  private final AdminMfa mfa;

  public AuthController(
      AuthService service, AuthRepository repo, AuthAttemptLimiter limiter, AdminMfa mfa,
      @Value("${moc.cookie-secure}") boolean secure) {
    this.service = service;
    this.repo = repo;
    this.secure = secure;
    this.limiter = limiter;
    this.mfa = mfa;
  }

  public record Register(
      @Email @NotBlank @Size(max = 254) String email,
      @NotBlank @Size(min = 8, max = 72) String password,
      @NotBlank @Size(max = 100) String name) {}

  public record Login(@Email @NotBlank @Size(max = 254) String email, @NotBlank @Size(max = 72) String password,
      @Pattern(regexp = "[0-9]{6}") String otp) {}

  @GetMapping("/csrf")
  Map<String, String> csrf(@Parameter(hidden = true) CsrfToken token) {
    return Map.of("token", token.getToken());
  }

  @PostMapping("/register")
  ResponseEntity<CurrentUser> register(@Valid @RequestBody Register req, HttpServletRequest request) {
    limiter.register(request);
    return authenticated(service.register(req.email(), req.password(), req.name()), 201, false, null);
  }

  @PostMapping("/login")
  ResponseEntity<CurrentUser> login(@Valid @RequestBody Login req, HttpServletRequest request) {
    limiter.login(request, req.email());
    var account = service.login(req.email(), req.password());
    boolean verified = mfa.verify(account.user(), req.otp());
    limiter.successfulLogin(req.email());
    return authenticated(account.user(), 200, verified, account.hash());
  }

  @GetMapping("/me")
  CurrentUser me(@AuthenticationPrincipal CurrentUser user) {
    return user;
  }

  @PostMapping("/logout")
  ResponseEntity<?> logout(@CookieValue(name = "MOC_AUTH", defaultValue = "") String token) {
    repo.revoke(AuthService.hash(token));
    return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", 0)).build();
  }

  private ResponseEntity<CurrentUser> authenticated(CurrentUser user, int status, boolean verified, String verifiedHash) {
    return ResponseEntity.status(status)
        .header(HttpHeaders.SET_COOKIE, cookie(service.issue(user, verified, verifiedHash), AuthJwt.LIFETIME.toSeconds()))
        .body(user);
  }

  private String cookie(String token, long age) {
    return ResponseCookie.from("MOC_AUTH", token)
        .httpOnly(true)
        .secure(secure)
        .sameSite("Lax")
        .path("/")
        .maxAge(age)
        .build()
        .toString();
  }
}
