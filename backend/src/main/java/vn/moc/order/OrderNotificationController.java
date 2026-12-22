package vn.moc.order;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
@RequestMapping("/api/notifications")
public class OrderNotificationController {
  private final OrderNotifications notifications;

  public OrderNotificationController(OrderNotifications notifications) {
    this.notifications = notifications;
  }

  @GetMapping
  OrderNotifications.Inbox list(@AuthenticationPrincipal CurrentUser user,
      @RequestParam(required = false) Long before, @RequestParam(defaultValue = "20") int limit,
      @RequestParam(required = false) OrderNotifications.Category category) {
    return notifications.list(OrderNotifications.account(user), before, limit, category);
  }

  @PostMapping("/{id}/read")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void read(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
    notifications.read(OrderNotifications.account(user), id);
  }

  @PostMapping("/read-all")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void readAll(@AuthenticationPrincipal CurrentUser user) {
    notifications.readAll(OrderNotifications.account(user));
  }
}
