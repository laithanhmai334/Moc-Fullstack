package vn.moc.order;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
public class BankPaymentController {
  private final BankPaymentService payments;
  private final OrderRepository orders;
  public BankPaymentController(BankPaymentService payments, OrderRepository orders) {
    this.payments=payments; this.orders=orders;
  }
  @GetMapping("/api/payment-options")
  org.springframework.http.ResponseEntity<BankPaymentService.Options> options(@AuthenticationPrincipal CurrentUser user) {
    return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
        .body(payments.options(user == null ? null : user.id()));
  }
  @PostMapping("/api/orders/{id}/transfer-reported")
  OrderView report(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
    payments.report(id,user.id()); return orders.get(id,user.id());
  }
  public record Confirmation(@NotBlank @Pattern(regexp="[A-Za-z0-9._/-]{3,100}") String transactionRef) {}
  @PostMapping("/api/admin/orders/{id}/confirm-payment")
  OrderView confirm(@AuthenticationPrincipal CurrentUser admin, @PathVariable long id,
      @Valid @RequestBody Confirmation input) {
    payments.confirm(id,admin.id(),input.transactionRef()); return orders.get(id,null);
  }
}
