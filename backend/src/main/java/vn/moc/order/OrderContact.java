package vn.moc.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record OrderContact(
    @NotBlank @Size(max = 100) String recipient,
    @NotBlank @Pattern(regexp = "[+0-9 ()-]{9,20}") String phone,
    @NotBlank @Size(min = 10, max = 500) String address) {
  public OrderContact {
    recipient = recipient == null ? null : recipient.strip();
    phone = phone == null ? null : phone.strip();
    address = address == null ? null : address.strip();
  }
}
