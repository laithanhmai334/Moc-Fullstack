package vn.moc.order;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
@RestController
public class SepayVaController {
 public record View(boolean available, @JsonProperty("remote_id") String remoteId,
     @JsonProperty("qr_url") String qrUrl, @JsonProperty("va_number") String vaNumber,
     @JsonProperty("bank_name") String bankName, @JsonProperty("account_name") String accountName,
     Long amount, @JsonProperty("paid_amount") Long paidAmount, @JsonProperty("last_error") String lastError,
     String orderStatus, Boolean reconciliationEnabled, Boolean reconciliationPending,
     Long refundedAmount, Long externalRefundDue) {}
 public record ExternalRefund(@Positive long amount,
     @NotBlank @Pattern(regexp="[A-Za-z0-9._/-]{1,100}") String reference,
     @NotBlank @Size(max=500) String note) {}

 private final SepayVaStore store;private final OrderRepository orders;private final SepayVaConfig config;
 public SepayVaController(SepayVaStore store,OrderRepository orders,SepayVaConfig config){this.store=store;this.orders=orders;this.config=config;}
 @GetMapping("/api/orders/{id}/sepay-va")
 View mine(@PathVariable long id,@AuthenticationPrincipal CurrentUser u){orders.get(id,u.id());return view(id);}
 @GetMapping("/api/admin/orders/{id}/sepay-va")
 View admin(@PathVariable long id){orders.get(id,null);return view(id,true);}
 @PostMapping("/api/admin/orders/{id}/sepay-va/reconcile")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 void reconcile(@PathVariable long id,@AuthenticationPrincipal CurrentUser actor){
  if(!config.enabled)throw ApiException.bad("SePay VA chưa được cấu hình");
  store.requestReconciliation(id,actor.id());
 }
 View view(long id){
  return view(id,false);
 }
 @PostMapping("/api/admin/orders/{id}/sepay-va/external-refund")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 void recordRefund(@PathVariable long id,@AuthenticationPrincipal CurrentUser actor,
     @Valid @RequestBody ExternalRefund request){
  store.recordExternalRefund(id,actor.id(),request.amount(),
      request.reference().toUpperCase(Locale.ROOT),request.note().strip());
 }
 private View view(long id,boolean admin){
  return store.db.query("""
      SELECT v.*,o.status AS order_status,%s AS external_refund_due
      FROM sepay_va_order v JOIN shop_order o ON o.id=v.order_id
      WHERE v.order_id=?
      """.formatted(SepayVaStore.EXTERNAL_REFUND_DUE), (rs, row) -> new View(true,rs.getString("remote_id"),rs.getString("qr_url"),
      rs.getString("va_number"),rs.getString("bank_name"),rs.getString("account_name"),rs.getLong("amount"),
      rs.getLong("paid_amount"),rs.getString("last_error"),rs.getString("order_status"),
      admin ? config.enabled&&rs.getString("remote_id")!=null : null,
      admin ? rs.getBoolean("manual_check_pending") : null,rs.getLong("refunded_amount"),
      admin ? rs.getLong("external_refund_due") : null),id).stream().findFirst()
      .orElseGet(() -> new View(false,null,null,null,null,null,null,null,null,null,null,null,null,null));
 }
}
