package vn.moc.delivery;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
public class CodLimitController {
  private final CodLimits limits;

  public CodLimitController(CodLimits limits) { this.limits = limits; }

  @GetMapping("/api/shipper/cod-limits")
  CodLimits.Status mine(@AuthenticationPrincipal CurrentUser actor) {
    return limits.read(actor.id());
  }

  @GetMapping("/api/admin/cod-limits")
  CodLimits.Overview overview() { return limits.overview(); }

  @PutMapping("/api/admin/cod-limits")
  CodLimits.Overview save(@RequestParam(required=false) Long shipperId,
      @Valid @RequestBody CodLimits.Policy policy, @AuthenticationPrincipal CurrentUser actor) {
    return limits.save(shipperId, policy, actor.id());
  }

  @DeleteMapping("/api/admin/cod-limits/{shipperId}")
  CodLimits.Overview reset(@PathVariable long shipperId) { return limits.reset(shipperId); }
}
