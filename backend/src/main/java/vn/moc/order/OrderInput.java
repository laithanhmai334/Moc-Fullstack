package vn.moc.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public record OrderInput(
    @NotNull java.util.UUID requestKey,
    @NotBlank @Size(max = 100) String recipient,
    @NotBlank @Pattern(regexp = "[+0-9 ()-]{9,20}") String phone,
    @NotBlank @Size(min = 10, max = 500) String address,
    @Pattern(regexp = "COD|BANK_TRANSFER|SEPAY") String paymentMethod,
    @NotEmpty @Size(max = 50) List<@NotNull @Valid Line> items,
    @Pattern(regexp = "HCM|OTHER") String deliveryZone,
    @Positive Long lateVoucherOrderId,
    @Positive Long expectedTotal,
    @Size(max=32) String promoCode) {
  public OrderInput(java.util.UUID key,String recipient,String phone,String address,String method,List<Line> items,
      String zone, Long voucher, Long total) {
    this(key,recipient,phone,address,method,items,zone,voucher,total,null);
  }
  public OrderInput(java.util.UUID requestKey, String recipient, String phone, String address,
      String paymentMethod, List<Line> items) {
    this(requestKey, recipient, phone, address, paymentMethod, items, null, null, null);
  }
  public record QuoteRequest(
      @NotEmpty @Size(max = 50) List<@NotNull @Valid Line> items,
      @Pattern(regexp = "COD|SEPAY") String paymentMethod,
      @Pattern(regexp = "HCM|OTHER") String deliveryZone,
      @Positive Long lateVoucherOrderId, @Size(max=32) String promoCode) {
    public QuoteRequest(List<Line> lines,String method,String zone,Long voucher) {
      this(lines,method,zone,voucher,null);
    }
  }
  public record Line(@Min(1) long productId, @Min(1) @Max(99) int quantity) {}
}
