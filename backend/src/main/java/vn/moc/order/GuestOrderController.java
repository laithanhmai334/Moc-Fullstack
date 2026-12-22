package vn.moc.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;
import vn.moc.auth.AuthAttemptLimiter;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/guest/orders")
public class GuestOrderController {
  private static final String COOKIE_PREFIX = "MOC_GUEST_";
  private static final String COOKIE_PATH = "/api/guest/orders";
  private final OrderService service;
  private final OrderRepository orders;
  private final OrderCancellationService cancellations;
  private final SepayService sepay;
  private final SepayVaController sepayVa;
  private final AuthAttemptLimiter limits;
  private final OrderNotifications notifications;
  private final boolean secure;

  public GuestOrderController(OrderService service, OrderRepository orders, OrderCancellationService cancellations,
      SepayService sepay, SepayVaController sepayVa, AuthAttemptLimiter limits, OrderNotifications notifications,
      @Value("${moc.cookie-secure}") boolean secure) {
    this.service = service;
    this.orders = orders;
    this.cancellations = cancellations;
    this.sepay = sepay;
    this.sepayVa = sepayVa;
    this.limits = limits;
    this.notifications = notifications;
    this.secure = secure;
  }

  @PostMapping
  ResponseEntity<OrderView> place(@RequestHeader("X-Guest-Checkout") String token,
      @Valid @RequestBody OrderInput input, HttpServletRequest request) {
    var hash = hashToken(token);
    if (hash == null) throw ApiException.bad("Mã đặt hàng không hợp lệ");
    limits.guestOrder(request);
    var order = service.placeGuest(hash, input);
    return ResponseEntity.status(HttpStatus.CREATED)
        .header(HttpHeaders.SET_COOKIE, cookie(order.id(), token, COOKIE_PATH, Duration.ofDays(30)).toString())
        .body(order);
  }

  @GetMapping
  List<OrderView> list(HttpServletRequest request, @RequestParam(required = false) Long before,
      @RequestParam(defaultValue = "21") int limit, @Valid @ModelAttribute OrderFilters filters) {
    OrderController.checkedLimit(before, limit);
    return orders.listGuest(proofs(request), before, limit, filters);
  }

  @GetMapping({"/notifications", "/{orderId}/notifications"})
  OrderNotifications.Inbox notifications(HttpServletRequest request,
      @RequestParam(required = false) Long before, @RequestParam(defaultValue = "20") int limit,
      @RequestParam(required = false) OrderNotifications.Category category) {
    return notifications.list(OrderNotifications.guest(proofs(request)), before, limit, category);
  }

  @PostMapping({"/notifications/{id}/read", "/{orderId}/notifications/{id}/read"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void readNotification(HttpServletRequest request, @PathVariable long id) {
    notifications.read(OrderNotifications.guest(proofs(request)), id);
  }

  @PostMapping({"/notifications/read-all", "/{orderId}/notifications/read-all"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void readAllNotifications(HttpServletRequest request) {
    notifications.readAll(OrderNotifications.guest(proofs(request)));
  }

  private Map<Long, String> proofs(HttpServletRequest request) {
    var proofs = new HashMap<Long, String>();
    var cookies = request.getCookies();
    if (cookies != null) {
      for (var cookie : cookies) {
        if (!cookie.getName().startsWith(COOKIE_PREFIX)) continue;
        String value = cookie.getName().substring(COOKIE_PREFIX.length());
        if (!value.matches("[1-9][0-9]{0,18}")) continue;
        String hash = hashToken(cookie.getValue());
        if (hash == null) continue;
        try {
          proofs.putIfAbsent(Long.parseLong(value), hash);
        } catch (NumberFormatException ignored) {
          // Cookie names can contain order IDs outside the database range.
        }
      }
    }
    return proofs;
  }

  @GetMapping("/{id}")
  OrderView one(@PathVariable long id, HttpServletRequest request) {
    return orders.getGuest(id, requireProof(request, id));
  }

  @PostMapping("/{id}/claim")
  ResponseEntity<Void> claim(@PathVariable long id, HttpServletRequest request, @AuthenticationPrincipal CurrentUser user) {
    orders.claimGuest(id, user.id(), readProof(request, id));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookie(id, "", COOKIE_PATH, Duration.ZERO).toString(),
            cookie(id, "", COOKIE_PATH + "/" + id, Duration.ZERO).toString())
        .build();
  }

  @PostMapping("/{id}/cancel")
  OrderView cancel(@PathVariable long id, HttpServletRequest request) {
    return cancellations.cancelGuest(id, requireProof(request, id));
  }

  @GetMapping("/{id}/sepay-va")
  SepayVaController.View sepayVa(@PathVariable long id, HttpServletRequest request) {
    orders.getGuest(id, requireProof(request, id));
    return sepayVa.view(id);
  }

  @PostMapping("/{id}/sepay")
  SepayService.Checkout sepay(@PathVariable long id, HttpServletRequest request) {
    return sepay.createGuest(id, requireProof(request, id));
  }

  @GetMapping("/{id}/sepay/{ref}")
  SepayService.Status sepayStatus(@PathVariable long id, @PathVariable String ref, HttpServletRequest request) {
    return sepay.guestStatus(id, ref, requireProof(request, id));
  }

  private ResponseCookie cookie(long id, String value, String path, Duration ttl) {
    return ResponseCookie.from(COOKIE_PREFIX + id, value).path(path)
        .httpOnly(true).secure(secure).sameSite("Lax").maxAge(ttl).build();
  }

  static String requireProof(HttpServletRequest request, long id) {
    var proof = readProof(request, id);
    if (proof == null) throw ApiException.missing();
    return proof;
  }

  private static String readProof(HttpServletRequest request, long id) {
    var cookie = WebUtils.getCookie(request, COOKIE_PREFIX + id);
    return cookie == null ? null : hashToken(cookie.getValue());
  }

  private static String hashToken(String token) {
    if (token == null || !token.matches("[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")) return null;
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
