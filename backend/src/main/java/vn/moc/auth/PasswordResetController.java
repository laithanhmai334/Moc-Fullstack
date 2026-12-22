package vn.moc.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth/password-reset")
public class PasswordResetController {
  private final PasswordResetService passwords;
  private final AuthAttemptLimiter limiter;

  public PasswordResetController(PasswordResetService passwords, AuthAttemptLimiter limiter) {
    this.passwords = passwords;
    this.limiter = limiter;
  }

  public record Availability(boolean enabled) {}
  public record Request(@Email @NotBlank @Size(max=254) String email) {}
  public record Confirmation(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{43}") String token,
      @NotBlank @Size(min=8, max=72) String password) {}

  @GetMapping
  Availability availability() {
    return new Availability(passwords.enabled());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void request(@Valid @RequestBody Request input, HttpServletRequest request) {
    limiter.passwordReset(request);
    passwords.request(input.email());
  }

  @PostMapping("/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void confirm(@Valid @RequestBody Confirmation input, HttpServletRequest request) {
    limiter.passwordReset(request);
    passwords.confirm(input.token(), input.password());
  }
}
