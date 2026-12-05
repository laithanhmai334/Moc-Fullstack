package vn.moc.order;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
@Component
public class SepayVaConfig {
 public final boolean enabled; public final String token,bank,webhookKey;
 public SepayVaConfig(@Value("${moc.sepay-va.enabled:false}") boolean enabled,
  @Value("${moc.sepay-va.api-token:}") String token,@Value("${moc.sepay-va.bank-account-id:}") String bank,
  @Value("${moc.sepay-va.webhook-key:}") String webhookKey){
  this.enabled=enabled;this.token=token.trim();this.bank=bank.trim();this.webhookKey=webhookKey.trim();
  if(enabled){UUID.fromString(this.bank);if(this.token.isBlank())throw new IllegalArgumentException("Thiếu SEPAY_VA_API_TOKEN");
   if(this.webhookKey.isBlank())throw new IllegalArgumentException("Thiếu SEPAY_VA_WEBHOOK_KEY");}
 }
}
