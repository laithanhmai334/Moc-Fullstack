package vn.moc.delivery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
public class CodHandoverController {
  private final CodHandoverService handovers;

  public CodHandoverController(CodHandoverService handovers) {
    this.handovers = handovers;
  }

  public record Submission(@NotNull @PositiveOrZero Integer revision, @Size(max=500) String note) {}

  public record Verification(@NotNull @PositiveOrZero Integer revision,
      @NotNull @PositiveOrZero @Digits(integer=16, fraction=0) @Max(9007199254740991L) BigDecimal amount,
      @Size(max=500) String note) {}

  @GetMapping("/api/shipper/deliveries/{id}/cod-handover")
  CodHandoverService.View mine(@PathVariable long id, @AuthenticationPrincipal CurrentUser actor) {
    return handovers.read(id, actor, false);
  }

  @PostMapping("/api/shipper/deliveries/{id}/cod-handover")
  CodHandoverService.View submit(@PathVariable long id, @AuthenticationPrincipal CurrentUser actor,
      @Valid @RequestBody Submission input) {
    return handovers.submit(id, input.revision(), input.note(), actor);
  }

  @GetMapping("/api/admin/orders/{id}/cod-handover")
  CodHandoverService.View read(@PathVariable long id, @AuthenticationPrincipal CurrentUser actor) {
    return handovers.read(id, actor, true);
  }

  @PostMapping("/api/admin/orders/{id}/cod-handover")
  CodHandoverService.View verify(@PathVariable long id, @AuthenticationPrincipal CurrentUser actor,
      @Valid @RequestBody Verification input) {
    return handovers.verify(id, input.revision(), input.amount().longValueExact(), input.note(), actor);
  }

  @PostMapping("/api/admin/orders/{id}/cod-handover/resolve")
  CodHandoverService.View resolve(@PathVariable long id, @AuthenticationPrincipal CurrentUser actor,
      @Valid @RequestBody Submission input) {
    return handovers.closeDiscrepancy(id, input.revision(), input.note(), actor);
  }
}
