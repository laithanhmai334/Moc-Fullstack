package vn.moc.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
@RequestMapping("/api/checkout/shipping")
public class CheckoutShippingController {
  private final JdbcTemplate db;

  public CheckoutShippingController(JdbcTemplate db) {
    this.db = db;
  }

  public record Shipping(
      @NotBlank @Size(max = 100) String recipient,
      @NotBlank @Pattern(regexp = "[+0-9 ()-]{9,20}") String phone,
      @NotBlank @Size(min = 10, max = 500) String address,
      @NotNull @Pattern(regexp = "HCM|OTHER") String deliveryZone) {}

  @GetMapping
  ResponseEntity<Shipping> get(@AuthenticationPrincipal CurrentUser user) {
    var saved = db.query("SELECT recipient,phone,address,delivery_zone FROM checkout_shipping WHERE user_id=?",
        (row, n) -> new Shipping(row.getString(1), row.getString(2), row.getString(3), row.getString(4)), user.id());
    return saved.isEmpty() ? ResponseEntity.noContent().build() : ResponseEntity.ok(saved.get(0));
  }

  @PutMapping
  ResponseEntity<Void> save(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Shipping shipping) {
    db.update("""
        INSERT INTO checkout_shipping(user_id,recipient,phone,address,delivery_zone) VALUES (?,?,?,?,?)
        ON CONFLICT (user_id) DO UPDATE SET recipient=EXCLUDED.recipient,phone=EXCLUDED.phone,
          address=EXCLUDED.address,delivery_zone=EXCLUDED.delivery_zone
        """, user.id(), shipping.recipient(), shipping.phone(), shipping.address(), shipping.deliveryZone());
    return ResponseEntity.noContent().build();
  }
}
