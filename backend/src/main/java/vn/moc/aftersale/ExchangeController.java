package vn.moc.aftersale;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.order.OrderContact;

@RestController
public class ExchangeController {
  private final ExchangeService exchanges;

  public ExchangeController(ExchangeService exchanges) {
    this.exchanges = exchanges;
  }

  public record Item(@Positive long productId, @Min(1) @Max(1000000) int quantity, @Positive Long replacementProductId,
      @Positive Long secondReplacementProductId, @Positive Long sourceExchangeId) {
    long firstReplacementId() {
      return replacementProductId == null ? productId : replacementProductId;
    }
  }
  public record Request(@NotNull UUID requestKey, @NotBlank @Size(max=1000) String reason,
      @NotEmpty @Size(max=50) List<@NotNull @Valid Item> items, @NotNull @Valid OrderContact contact,
      @Positive Long combinedReplacementProductId) {}
  public record Decision(@Pattern(regexp="APPROVED|REJECTED|COMPLETED|PICKED_UP|INSPECTED|RETURNED_TO_CUSTOMER") @NotNull String status,
      @Size(max=1000) String note, boolean replacementInStore) {}
  public record PickupAssignment(@Positive long shipperId, LocalDate pickupDate) {}
  public record ReplacementAssignment(@Positive long shipperId, LocalDate date, @Size(max=500) String reason) {}
  public record HandoffFailure(@NotBlank @Size(max=500) String reason) {}

  @PostMapping("/api/shipper/{stage:exchange-pickups|exchange-deliveries}/{id}/failed")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void failHandoff(@PathVariable String stage, @PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      @Valid @RequestBody HandoffFailure input) {
    exchanges.reportHandoffFailure(id, user.id(), "exchange-deliveries".equals(stage), input.reason());
  }

  @GetMapping("/api/orders/{orderId}/exchanges")
  ExchangeService.State customer(@PathVariable long orderId, @AuthenticationPrincipal CurrentUser user) {
    return exchanges.customer(orderId, user.id());
  }

  @PostMapping(value="/api/orders/{orderId}/exchanges", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  ExchangeService.State request(@PathVariable long orderId, @AuthenticationPrincipal CurrentUser user,
      @Valid @RequestPart("request") Request request, @RequestPart("files") List<MultipartFile> files) {
    return exchanges.request(orderId, user.id(), request, ExchangeEvidence.read(files));
  }

  @PostMapping("/api/orders/{orderId}/exchanges/{id}/cancel")
  ExchangeService.State cancel(@PathVariable long orderId, @PathVariable long id,
      @AuthenticationPrincipal CurrentUser user) {
    return exchanges.cancel(orderId, id, user.id());
  }

  @GetMapping("/api/admin/exchanges")
  List<ExchangeService.Exchange> queue(@RequestParam(defaultValue="") String status,
      @RequestParam(defaultValue="0") int page) {
    return exchanges.queue(status, page);
  }

  @GetMapping("/api/admin/exchanges/{id}")
  ExchangeService.Exchange detail(@PathVariable long id) {
    return exchanges.detail(id);
  }

  @PatchMapping("/api/admin/exchanges/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void transition(@PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      @Valid @RequestBody Decision decision) {
    exchanges.transition(id, user.id(), decision.status(), decision.note(), decision.replacementInStore());
  }

  @GetMapping("/api/admin/exchanges/{id}/{task:pickup|replacement-delivery}/candidates")
  vn.moc.delivery.ShipperAvailability.Options candidates(@PathVariable long id,@PathVariable String task,
      @RequestParam(required=false) LocalDate date,@RequestParam(defaultValue="") String q) {
    return exchanges.candidates(id,task,date,q);
  }

  @PutMapping("/api/admin/exchanges/{id}/pickup")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void assignPickup(@PathVariable long id, @Valid @RequestBody PickupAssignment input) {
    exchanges.assignPickup(id, input.shipperId(), input.pickupDate());
  }

  @GetMapping("/api/shipper/exchange-pickups")
  List<ExchangeService.Pickup> pickups(@AuthenticationPrincipal CurrentUser user,
      @RequestParam(defaultValue="0") int page, @RequestParam(required=false) Long exchangeId,
      @RequestParam(defaultValue="false") boolean completed,
      @RequestParam(defaultValue="false") boolean includeCompleted) {
    return exchanges.pickups(user.id(), page, exchangeId, completed, includeCompleted);
  }

  @GetMapping("/api/shipper/exchanges/{id}")
  ExchangeService.ShipperExchange shipperDetail(@PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      @RequestParam(required=false) @Pattern(regexp="pickup|delivery") String task) {
    return exchanges.shipperDetail(id, user.id(), task);
  }

  @GetMapping("/api/shipper/exchanges/{id}/order")
  ExchangeService.ShipperOriginalOrder shipperOriginalOrder(@PathVariable long id,
      @AuthenticationPrincipal CurrentUser user) {
    return exchanges.shipperOriginalOrder(id, user.id());
  }

  @PostMapping(value="/api/shipper/exchange-pickups/{id}/complete", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void pickup(@PathVariable long id, @AuthenticationPrincipal CurrentUser user, @RequestParam MultipartFile photo) {
    exchanges.pickup(id, user.id(), photo);
  }

  @PutMapping("/api/admin/exchanges/{id}/replacement-delivery")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void assignReplacement(@PathVariable long id, @Valid @RequestBody ReplacementAssignment input) {
    exchanges.assignReplacement(id, input.shipperId(), input.date(), input.reason());
  }

  @GetMapping("/api/shipper/exchange-deliveries")
  List<ExchangeService.ReplacementDelivery> replacementDeliveries(@AuthenticationPrincipal CurrentUser user,
      @RequestParam(defaultValue="0") int page, @RequestParam(required=false) Long exchangeId,
      @RequestParam(defaultValue="false") boolean includeCompleted) {
    return exchanges.replacementDeliveries(user.id(), page, exchangeId, includeCompleted);
  }

  @PostMapping(value="/api/shipper/exchange-deliveries/{id}/complete", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void completeReplacement(@PathVariable long id, @AuthenticationPrincipal CurrentUser user, @RequestParam MultipartFile photo) {
    exchanges.completeReplacement(id, user.id(), photo);
  }

  @GetMapping(value="/api/admin/exchanges/{id}/handoff-photos/{kind}", produces=MediaType.IMAGE_JPEG_VALUE)
  ResponseEntity<byte[]> handoffPhoto(@PathVariable long id, @PathVariable String kind) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
        .header("X-Content-Type-Options", "nosniff")
        .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=exchange-photo.jpg")
        .body(exchanges.handoffPhoto(id, kind));
  }

  @GetMapping("/api/exchanges/{id}/evidence/{fileId}")
  ResponseEntity<byte[]> customerEvidence(@PathVariable long id, @PathVariable long fileId,
      @AuthenticationPrincipal CurrentUser user) {
    return attachment(fileId, exchanges.evidence(id, fileId, user.id()));
  }

  @GetMapping("/api/admin/exchanges/{id}/evidence/{fileId}")
  ResponseEntity<byte[]> adminEvidence(@PathVariable long id, @PathVariable long fileId) {
    return attachment(fileId, exchanges.evidence(id, fileId, null));
  }

  private ResponseEntity<byte[]> attachment(long id, ExchangeEvidence evidence) {
    return ResponseEntity.ok().contentType(MediaType.parseMediaType(evidence.mediaType()))
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=exchange-" + id + evidence.extension())
        .header("X-Content-Type-Options", "nosniff")
        .cacheControl(CacheControl.noStore()).body(evidence.content());
  }
}
