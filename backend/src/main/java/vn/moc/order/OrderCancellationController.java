package vn.moc.order;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
@RestController
public class OrderCancellationController {
 private final OrderCancellationService service;
 public OrderCancellationController(OrderCancellationService service){this.service=service;}
 @PostMapping("/api/orders/{id}/cancel")
 OrderView cancel(@AuthenticationPrincipal CurrentUser user,@PathVariable long id){return service.cancel(id,user.id());}

 public record StaffCancellation(@NotBlank @Size(max=500) String note) {}
 public record Inspected(@jakarta.validation.constraints.Positive long productId,
     @NotNull @jakarta.validation.constraints.Min(0) Integer good) {}
 public record StockReturn(@NotNull Boolean resellable, @Size(max=500) String note,
     @Size(max=50) java.util.List<@Valid @NotNull Inspected> items) {}

 @PostMapping("/api/admin/orders/{id}/cancel")
 OrderView cancelByAdmin(@AuthenticationPrincipal CurrentUser user,@PathVariable long id,
     @Valid @RequestBody StaffCancellation request) {
  return service.cancelByAdmin(id,user.id(),request.note());
 }

 @PostMapping("/api/admin/orders/{id}/stock-return")
 OrderView receiveStockReturn(@AuthenticationPrincipal CurrentUser user,@PathVariable long id,
     @Valid @RequestBody StockReturn request) {
  return service.receiveStockReturn(id,user.id(),request.resellable(),request.note(),request.items());
 }
}
