package vn.moc.auth;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;
@RestController
@RequestMapping("/api/auth")
public class SessionActivityController {
 private final AuthRepository repo;
 public SessionActivityController(AuthRepository repo){this.repo=repo;}
 @GetMapping("/session-status")
 public AuthRepository.SessionStatus status(@AuthenticationPrincipal CurrentUser user,
     @CookieValue(name="MOC_AUTH",defaultValue="") String token) {
  require(user,token);
  return repo.sessionStatus(AuthService.hash(token)).orElseThrow(SessionActivityController::expired);
 }
 @PostMapping("/activity")
 public AuthRepository.SessionStatus activity(@AuthenticationPrincipal CurrentUser user,
     @CookieValue(name="MOC_AUTH",defaultValue="") String token) {
  require(user,token);String hash=AuthService.hash(token);
  if(!repo.recordActivity(hash))throw expired();
  return repo.sessionStatus(hash).orElseThrow(SessionActivityController::expired);
 }
 private static void require(CurrentUser user,String token){if(user==null||token.isBlank())throw expired();}
 private static ApiException expired(){return new ApiException(HttpStatus.UNAUTHORIZED,"Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");}
}
