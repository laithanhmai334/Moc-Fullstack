package vn.moc.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;

@RestController
public class DeliveryController {
  private final DeliveryService deliveries;
  private final DeliveryPhoto photos;
  public DeliveryController(DeliveryService deliveries, DeliveryPhoto photos) {
    this.deliveries = deliveries;
    this.photos = photos;
  }
  public record Assignment(@Positive long shipperId) {}
  @GetMapping("/api/admin/deliveries")
  List<DeliveryView> all(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue="0") int page,
      @RequestParam(defaultValue="false") boolean openCod) {
    return deliveries.list(user, true, page, openCod);
  }
  @GetMapping("/api/admin/delivery/users")
  List<Map<String,Object>> users(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue="") String q,
      @RequestParam(defaultValue="false") boolean shippersOnly) {
    return deliveries.users(user, q, shippersOnly);
  }
  @PatchMapping("/api/admin/delivery/users/{id}/shipper")
  Map<String,Boolean> promote(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    deliveries.promote(id, user);
    return Map.of("success", true);
  }
  @GetMapping("/api/admin/orders/{id}/delivery/candidates")
  ShipperAvailability.Options candidates(@PathVariable long id,@RequestParam(defaultValue="") String q) {
    return deliveries.candidates(id,q);
  }
  @PutMapping("/api/admin/orders/{id}/delivery")
  DeliveryView assign(@PathVariable long id, @AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Assignment input) {
    return deliveries.assign(id, input.shipperId(), user);
  }
  @GetMapping("/api/shipper/deliveries")
  List<DeliveryView> mine(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue="0") int page,
      @RequestParam(defaultValue="false") boolean openCod) {
    return deliveries.list(user, false, page, openCod);
  }
  @GetMapping("/api/orders/{id}/delivery")
  DeliveryView one(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return deliveries.readDetail(id, user);
  }
  @PostMapping("/api/shipper/deliveries/{id}/start")
  DeliveryView start(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return deliveries.start(id, user);
  }
  @PostMapping("/api/shipper/deliveries/{id}/failed")
  DeliveryView fail(@PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      @Valid @RequestBody DeliveryService.Failure input) {
    return deliveries.fail(id, input, user);
  }
  @PostMapping(value="/api/shipper/deliveries/{id}/complete", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  DeliveryView complete(@PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      @RequestParam UUID requestKey, @RequestParam long codCollected,
      @RequestParam(defaultValue="") String note, @RequestParam MultipartFile photo) {
    // Check assignment before decoding an untrusted upload.
    deliveries.read(id, user);
    return deliveries.complete(id, requestKey, codCollected, note, photos.normalize(photo), user);
  }
  @GetMapping(value="/api/orders/{id}/delivery/photo", produces=MediaType.IMAGE_JPEG_VALUE)
  ResponseEntity<byte[]> photo(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store")
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=delivery.jpg")
        .body(deliveries.photo(id, user));
  }
}
