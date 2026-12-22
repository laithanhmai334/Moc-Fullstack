package vn.moc.order;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.delivery.DeliveryPhoto;
import vn.moc.order.OrderDisputes.Audience;
import vn.moc.order.OrderDisputes.Kind;
import vn.moc.order.OrderDisputes.Scope;

@RestController
class OrderDisputeController {
  private static final String CUSTOMER = "/api/orders/{order}";
  private static final String GUEST = "/api/guest/orders/{order}";
  private static final String STAFF = "/api/admin/orders/{order}";
  private final OrderDisputes disputes;
  private final DeliveryPhoto photos;

  OrderDisputeController(OrderDisputes disputes, DeliveryPhoto photos) {
    this.disputes = disputes;
    this.photos = photos;
  }

  @GetMapping({CUSTOMER + "/disputes", GUEST + "/disputes", STAFF + "/disputes"})
  ResponseEntity<?> list(@PathVariable long order, @AuthenticationPrincipal CurrentUser user, HttpServletRequest request) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(disputes.list(scope(order, user, request)));
  }

  @PostMapping(value={CUSTOMER + "/disputes", GUEST + "/disputes"}, consumes="multipart/form-data")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void open(@PathVariable long order, @AuthenticationPrincipal CurrentUser user, HttpServletRequest request,
      @RequestParam Kind kind, @RequestParam @NotBlank @Size(max=500) String note,
      @RequestParam(required=false) MultipartFile photo) {
    disputes.open(scope(order, user, request), kind, note.strip(), image(photo));
  }

  @PostMapping(value=STAFF + "/disputes/{id}/evidence", consumes="multipart/form-data")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void evidence(@PathVariable long order, @PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      HttpServletRequest request, @RequestParam @NotBlank @Size(max=500) String note,
      @RequestParam(required=false) MultipartFile photo) {
    disputes.staffEvidence(scope(order, user, request), id, note.strip(), image(photo));
  }

  @PostMapping(value=STAFF + "/disputes/employee-fault", consumes="multipart/form-data")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void employeeFault(@PathVariable long order, @AuthenticationPrincipal CurrentUser user,
      HttpServletRequest request, @RequestParam @Positive long employee,
      @RequestParam(defaultValue="DELIVERY") OrderDisputes.Cause cause,
      @RequestParam @NotBlank @Size(max=500) String note, @RequestParam(required=false) MultipartFile photo) {
    disputes.employeeFault(scope(order, user, request), employee, cause, note.strip(), image(photo));
  }

  @PostMapping(value=STAFF + "/disputes/{id}/decision", consumes="multipart/form-data")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void decision(@PathVariable long order, @PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      HttpServletRequest request, @RequestParam boolean approve,
      @RequestParam(defaultValue="MINOR") OrderDisputes.Severity severity, @RequestParam @NotBlank @Size(max=500) String note,
      @RequestParam(required=false) MultipartFile photo) {
    disputes.decide(scope(order, user, request), id, approve, note.strip(), image(photo), severity);
  }

  record Bank(@NotBlank @Size(max=100) String bank, @NotBlank @Pattern(regexp="[0-9]{4,34}") String number,
      @NotBlank @Size(max=100) String name) {}

  @PostMapping({CUSTOMER + "/disputes/{id}/bank", GUEST + "/disputes/{id}/bank"})
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void bank(@PathVariable long order, @PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      HttpServletRequest request, @Valid @RequestBody Bank bank) {
    disputes.bankDetails(scope(order, user, request), id, bank.bank().strip(), bank.number(), bank.name().strip());
  }

  @PostMapping(value=STAFF + "/disputes/{id}/refund", consumes="multipart/form-data")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void completeRefund(@PathVariable long order, @PathVariable long id, @AuthenticationPrincipal CurrentUser user,
      HttpServletRequest request, @RequestParam @Positive long amount,
      @RequestParam @Pattern(regexp="[A-Za-z0-9._/-]{1,100}") String reference,
      @RequestParam @NotBlank @Size(max=500) String note, @RequestParam MultipartFile photo) {
    disputes.completeRefund(scope(order, user, request), id, amount, reference, note.strip(), image(photo));
  }

  @GetMapping(value={CUSTOMER + "/disputes/{id}/evidence/{file}", GUEST + "/disputes/{id}/evidence/{file}",
      STAFF + "/disputes/{id}/evidence/{file}"}, produces="image/jpeg")
  ResponseEntity<byte[]> photo(@PathVariable long order, @PathVariable long id, @PathVariable long file,
      @AuthenticationPrincipal CurrentUser user, HttpServletRequest request) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(disputes.photo(scope(order, user, request), id, file));
  }

  private byte[] image(MultipartFile photo) {
    return photo == null || photo.isEmpty() ? null : photos.normalize(photo);
  }

  private Scope scope(long order, CurrentUser user, HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (path.startsWith("/api/guest/")) return new Scope(order, null, GuestOrderController.requireProof(request, order), Audience.CUSTOMER);
    if (path.startsWith("/api/admin/")) return new Scope(order, user, null,
        "ADMIN".equals(user.role()) ? Audience.ADMIN : Audience.EMPLOYEE);
    return new Scope(order, user, null, Audience.CUSTOMER);
  }
}
