package vn.moc.admin;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
@RequestMapping("/api/admin/stock-receipts")
public class StockReceiptController {
  private final StockReceiptService receipts;

  public StockReceiptController(StockReceiptService receipts) {
    this.receipts = receipts;
  }

  public record Item(@Positive long productId, @Min(1) @Max(1000000) int quantity,
      @NotBlank @Size(max=80) String code, @NotNull LocalDate made, @NotNull LocalDate expiry) {}
  public record Manual(@NotNull UUID requestKey, @NotNull @Positive Long supplierId, @Size(max=500) String note,
      @NotEmpty @Size(max=200) List<@NotNull @Valid Item> items) {}

  @GetMapping
  List<StockReceiptService.Summary> list(@RequestParam(defaultValue="0") int page) {
    return receipts.list(AdminQuery.offset(page));
  }

  @GetMapping("/{id}")
  StockReceiptService.Receipt detail(@PathVariable long id) {
    return receipts.detail(id);
  }

  @PostMapping
  StockReceiptService.Receipt manual(@Valid @RequestBody Manual input, @AuthenticationPrincipal CurrentUser user) {
    return receipts.manual(input, user.id(), Map.of());
  }
}
