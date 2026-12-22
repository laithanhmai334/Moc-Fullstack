package vn.moc.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@RestController
public class OrderController {
  private final OrderService service;
  private final OrderRepository repo;

  public OrderController(OrderService service, OrderRepository repo) {
    this.service = service;
    this.repo = repo;
  }

  @PostMapping("/api/orders")
  @ResponseStatus(HttpStatus.CREATED)
  OrderView place(@AuthenticationPrincipal CurrentUser u, @Valid @RequestBody OrderInput p) {
    return service.place(u.id(), p);
  }

  @PostMapping("/api/orders/quote")
  OrderService.Quote quote(@AuthenticationPrincipal CurrentUser u, @Valid @RequestBody OrderInput.QuoteRequest input) {
    return service.quote(u == null ? null : u.id(), input);
  }

  @GetMapping("/api/orders")
  List<OrderView> mine(@AuthenticationPrincipal CurrentUser u, @RequestParam(required = false) Long before,
      @RequestParam(defaultValue = "21") int limit, @Valid @ModelAttribute OrderFilters filters) {
    return repo.list(u.id(), before, checkedLimit(before, limit), false, filters);
  }

  @GetMapping("/api/orders/{id}")
  OrderView one(@AuthenticationPrincipal CurrentUser u, @PathVariable long id) {
    return repo.get(id, u.id());
  }

  @GetMapping("/api/admin/orders")
  List<OrderView> all(@RequestParam(required = false) Long before,
      @RequestParam(defaultValue = "21") int limit, @RequestParam(defaultValue = "false") boolean issues,
      @RequestParam(required = false) OrderView.ActionStatus actionStatus, @Valid @ModelAttribute OrderFilters filters) {
    return repo.list(null, before, checkedLimit(before, limit), issues, filters, actionStatus);
  }

  @GetMapping("/api/admin/orders/{id}")
  OrderView adminOrder(@PathVariable long id) {
    return repo.get(id, null);
  }

  static int checkedLimit(Long before, int limit) {
    if (limit < 1 || limit > 100 || (before != null && before < 1)) {
      throw ApiException.bad("Phân trang không hợp lệ");
    }
    return limit;
  }

  public record Status(@NotNull @Pattern(regexp = "CONFIRMED|SHIPPING|DELIVERED") String status) {}

  @PatchMapping("/api/admin/orders/{id}")
  OrderView status(@PathVariable long id, @Valid @RequestBody Status p, @AuthenticationPrincipal CurrentUser user) {
    if ("EMPLOYEE".equals(user.role()) && !"CONFIRMED".equals(p.status())) {
      throw new ApiException(HttpStatus.FORBIDDEN, "Employee chỉ có thể xác nhận đơn");
    }
    return service.advance(id, p.status(), false, user.id());
  }
}
