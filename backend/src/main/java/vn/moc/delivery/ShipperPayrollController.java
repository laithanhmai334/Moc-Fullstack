package vn.moc.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.delivery.PayrollCalculation.Terms;

@RestController
public class ShipperPayrollController {
  private static final String ADMIN = "/api/admin/shipper-payroll";
  private static final String SELF = "/api/staff/me/payroll";
  private final ShipperPayrollService payroll;
  private final DeliveryPhoto photos;

  public ShipperPayrollController(ShipperPayrollService payroll, DeliveryPhoto photos) {
    this.payroll = payroll;
    this.photos = photos;
  }

  public record PaySettings(
      @NotNull @PositiveOrZero @Digits(integer=10,fraction=0) @DecimalMax("1000000000") BigDecimal basePay,
      @NotNull @PositiveOrZero @Digits(integer=8,fraction=0) @DecimalMax("10000000") BigDecimal perDeliveryPay,
      @PositiveOrZero @Digits(integer=10,fraction=0) @DecimalMax("1000000000") BigDecimal qualityBudget,
      @Valid Terms terms, @NotNull @PositiveOrZero Long revision) {}

  public record Payment(@NotNull @PositiveOrZero Long deliveryCount, @PositiveOrZero Integer reductionPercent,
      @PositiveOrZero Long faultCount, @NotNull @PositiveOrZero Long revision, String fingerprint) {}

  record Message(@NotNull @Positive Long revision, @NotBlank @Size(max=500) String message) {}
  record Receipt(@NotNull @Positive Long revision) {}

  @GetMapping(ADMIN)
  List<ShipperPayrollView> list(@RequestParam String month, @RequestParam(defaultValue="0") int page) {
    return payroll.list(month,page);
  }

  @PutMapping(ADMIN + "/{id}")
  ShipperPayrollView save(@PathVariable long id, @RequestParam String month, @Valid @RequestBody PaySettings s) {
    return payroll.save(id,month,s.basePay().longValueExact(),s.perDeliveryPay().longValueExact(),s.revision(),
        s.qualityBudget() == null ? null : s.qualityBudget().longValueExact(),s.terms());
  }

  @PostMapping(value=ADMIN + "/{id}/paid", consumes=MediaType.APPLICATION_JSON_VALUE)
  ShipperPayrollView markPaid(@PathVariable long id, @RequestParam String month,
      @Valid @RequestBody Payment p, @AuthenticationPrincipal CurrentUser actor) {
    return payroll.markPaid(id,month,p.deliveryCount(),p.revision(),actor.id(),p.reductionPercent(),
        p.faultCount(),p.fingerprint(),null);
  }

  @PostMapping(value=ADMIN + "/{id}/paid", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
  ShipperPayrollView transfer(@PathVariable long id, @RequestParam String month,
      @Valid @RequestPart Payment payment, @RequestPart MultipartFile proof, @AuthenticationPrincipal CurrentUser actor) {
    return payroll.markPaid(id,month,payment.deliveryCount(),payment.revision(),actor.id(),payment.reductionPercent(),
        payment.faultCount(),payment.fingerprint(),photos.normalize(proof));
  }

  @GetMapping({"/api/shipper/payroll",SELF})
  ShipperPayrollView mine(@RequestParam String month, @AuthenticationPrincipal CurrentUser actor) {
    return payroll.mine(actor.id(),month);
  }

  @PostMapping(SELF + "/complaints")
  ShipperPayrollView complain(@RequestParam String month, @Valid @RequestBody Message body,
      @AuthenticationPrincipal CurrentUser actor) {
    return payroll.discuss(actor.id(),month,body.revision(),body.message(),null);
  }

  @PostMapping(ADMIN + "/{id}/reply")
  ShipperPayrollView reply(@PathVariable long id, @RequestParam String month, @Valid @RequestBody Message body,
      @AuthenticationPrincipal CurrentUser actor) {
    return payroll.discuss(id,month,body.revision(),body.message(),actor.id());
  }

  @PostMapping(SELF + "/received")
  ShipperPayrollView receive(@RequestParam String month, @Valid @RequestBody Receipt body,
      @AuthenticationPrincipal CurrentUser actor) {
    return payroll.receive(actor.id(),month,body.revision());
  }

  @GetMapping({ADMIN + "/{id}/proof", SELF + "/proof"})
  ResponseEntity<byte[]> proof(@PathVariable(required=false) Long id, @RequestParam String month,
      @AuthenticationPrincipal CurrentUser actor) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
        .body(payroll.proof(id == null ? actor.id() : id,month));
  }

  @GetMapping({ADMIN + "/export/{format}", ADMIN + "/{id}/export/{format}", SELF + "/export/{format}"})
  ResponseEntity<byte[]> export(@PathVariable String format, @PathVariable(required=false) Long id,
      @RequestParam String month, @AuthenticationPrincipal CurrentUser actor) throws java.io.IOException {
    boolean all = id == null && actor.role().equals("ADMIN");
    var rows = all ? payroll.all(month) : List.of(payroll.mine(id == null ? actor.id() : id,month));
    return PayrollExport.download(rows,month,format,!all);
  }
}
