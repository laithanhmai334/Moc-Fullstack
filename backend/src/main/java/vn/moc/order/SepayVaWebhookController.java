package vn.moc.order;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
public class SepayVaWebhookController {
  private final SepayVaConfig config;
  private final SepayVaStore store;

  public SepayVaWebhookController(SepayVaConfig config, SepayVaStore store) {
    this.config = config;
    this.store = store;
  }

  public record Transfer(@Positive long id, @NotBlank @Size(max=10) String transferType,
      @Size(max=50) String subAccount, @Size(max=50) String code,
      @Positive long transferAmount, @Size(max=150) String referenceCode,
      @Size(max=20) String transactionDate) {}

  @PostMapping("/api/payments/sepay/va-webhook")
  Map<String, Boolean> receive(@RequestHeader(value="Authorization", defaultValue="") String authorization,
      @Valid @RequestBody Transfer transfer) {
    if (!config.enabled) throw ApiException.missing();
    if (!MessageDigest.isEqual(("Apikey " + config.webhookKey).getBytes(StandardCharsets.UTF_8),
        authorization.getBytes(StandardCharsets.UTF_8)))
      throw new ApiException(HttpStatus.UNAUTHORIZED, "Xác thực webhook không hợp lệ");
    if ("in".equals(transfer.transferType())) store.acceptWebhook(config.bank, transfer);
    return Map.of("success", true);
  }
}
