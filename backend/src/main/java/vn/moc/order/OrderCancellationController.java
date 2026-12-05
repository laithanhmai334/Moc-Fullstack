package vn.moc.order;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
@RestController
public class OrderCancellationController {
 private final OrderCancellationService service;
 public OrderCancellationController(OrderCancellationService service){this.service=service;}
 @PostMapping("/api/orders/{id}/cancel")
 OrderView cancel(@AuthenticationPrincipal CurrentUser user,@PathVariable long id){return service.cancel(id,user.id());}
}
