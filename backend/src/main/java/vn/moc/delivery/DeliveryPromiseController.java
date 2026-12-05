package vn.moc.delivery;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
public class DeliveryPromiseController {
  private final DeliveryPromiseService promises;

  public DeliveryPromiseController(DeliveryPromiseService promises) {
    this.promises = promises;
  }

  @GetMapping("/api/orders/{id}/delivery-promise")
  Map<String,Object> read(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return promises.read(id, user.id());
  }

  @PostMapping("/api/orders/{id}/late-voucher")
  Map<String,Object> claim(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return promises.claim(id, user.id());
  }

  @GetMapping("/api/orders/late-vouchers")
  List<Long> available(@AuthenticationPrincipal CurrentUser user) {
    return promises.available(user.id());
  }

  @GetMapping("/api/admin/deliveries/{id}/eta")
  Map<String,Object> adminDates(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return promises.adminDates(id, user.id());
  }

  record Revision(@NotNull LocalDate date, @NotBlank @Size(max=500) String reason) {}

  @PatchMapping("/api/admin/deliveries/{id}/eta")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void revise(@PathVariable long id, @AuthenticationPrincipal CurrentUser user,
              @Valid @RequestBody Revision revision) {
    promises.revise(id, user.id(), revision.date(), revision.reason());
  }
}
