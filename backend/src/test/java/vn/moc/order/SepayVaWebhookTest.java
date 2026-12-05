package vn.moc.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import vn.moc.auth.AuthService;
import vn.moc.auth.CurrentUser;
import vn.moc.delivery.DeliveryService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "moc.sepay-va.enabled=true",
    "moc.sepay-va.api-token=synthetic-provider-token",
    "moc.sepay-va.webhook-key=synthetic-webhook-key",
    "moc.sepay-va.bank-account-id=00000000-0000-4000-8000-000000000001",
    "moc.sepay-va.initial-delay-ms=3600000"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SepayVaWebhookTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired AuthService auth;
  @Autowired JdbcTemplate db;
  @Autowired OrderService orders;
  @Autowired OrderRepository orderRepository;
  @Autowired SepayVaWorker worker;
  @Autowired OrderCancellationService cancellations;
  @Autowired SepayVaConfig config;
  @Autowired SepayVaStore store;
  @Autowired SepayVaRefunds refunds;
  @Autowired DeliveryService deliveries;
  @MockitoBean SepayVaApi api;

  @Test
  void cancelledDeliveryRefundRetriesWithSameKeyAndWaitsForProviderConfirmation() {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    var owner = auth.register("synthetic-refund-owner@test.local", UUID.randomUUID().toString(), "Sample");
    var courier = auth.register("synthetic-refund-shipper@test.local", UUID.randomUUID().toString(), "Sample");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE id=?", courier.id());
    var shipper = new CurrentUser(courier.id(), courier.email(), courier.name(), "SHIPPER");
    long admin = db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1", Long.class);
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      String remote = UUID.randomUUID().toString();
      String transaction = "123456";
      db.update("UPDATE sepay_va_order SET remote_id=? WHERE order_id=?", remote, id);
      store.received(id, order.total(), List.of(Map.of("id", transaction, "amount", order.total())));
      db.update("UPDATE shop_order SET status='SHIPPING' WHERE id=?", id);
      db.update("INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status) VALUES(?,?,?,'OUT_FOR_DELIVERY')",
          id, courier.id(), admin);
      deliveries.fail(id, DeliveryService.FailureKind.CUSTOMER_UNREACHABLE, null, null, shipper);
      assertThat(orderRepository.get(id, owner.id()).refundStatus()).isEqualTo("PENDING");
      verifyNoInteractions(api);

      String path = "/transactions/" + transaction + "/refund";
      String key = "moc-delivery-refund-" + transaction;
      String providerId = "RF-SYNTHETIC";
      var data = new java.util.HashMap<String,Object>(Map.of("refund_id", providerId,
          "transaction_id", transaction, "order_id", remote, "currency", "VND", "amount", order.total(), "status", "pending"));
      when(api.call("POST", path, Map.of("refund_amount", order.total()), key))
          .thenThrow(new SepayVaApi.Failure(503)).thenReturn(mapper.valueToTree(Map.of("data", data)));
      refunds.tick();
      assertThat(orderRepository.get(id, owner.id()).refundStatus()).isEqualTo("PENDING");
      db.update("UPDATE sepay_va_refund SET next_check=CURRENT_TIMESTAMP WHERE order_id=?", id);
      refunds.tick();
      assertThat(orderRepository.get(id, owner.id()).refundStatus()).isEqualTo("PENDING");
      data.put("status", "succeeded");
      when(api.call("GET", "/bank-accounts/" + config.bank + "/refunds/" + providerId, null, null))
          .thenReturn(mapper.valueToTree(Map.of("data", data)));
      db.update("UPDATE sepay_va_refund SET next_check=CURRENT_TIMESTAMP WHERE order_id=?", id);
      refunds.tick();
      refunds.tick();
      assertThat(orderRepository.get(id, owner.id()).refundStatus()).isEqualTo("REFUNDED");
      verify(api, times(2)).call("POST", path, Map.of("refund_amount", order.total()), key);
      verify(api).call("GET", "/bank-accounts/" + config.bank + "/refunds/" + providerId, null, null);
      verifyNoMoreInteractions(api);
    } finally {
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id IN (?,?)", courier.id(), owner.id());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void verifiesPaymentOnlyAfterAuthenticatedWebhookAndIgnoresReplay(boolean cancelBeforeTransfer) throws Exception {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    String email = "synthetic-webhook@test.local";
    var owner = auth.register(email, UUID.randomUUID().toString(), "Sample");
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      String remote = UUID.randomUUID().toString();
      String va = "DEMO123456";
      String reference = "SAMPLE123456";
      db.update("UPDATE sepay_va_order SET remote_id=?,va_number=? WHERE order_id=?", remote, va, order.id());
      String code = db.queryForObject("SELECT code FROM sepay_va_order WHERE order_id=?", String.class, order.id());

      if (cancelBeforeTransfer) cancellations.cancel(order.id(), owner.id());
      worker.tick();
      verifyNoInteractions(api);
      var event = mapper.writeValueAsString(Map.of("id", 1001, "subAccount", va,
          "referenceCode", reference, "transferType", "in", "transferAmount", order.total()));
      String path = "/api/payments/sepay/va-webhook";
      mvc.perform(post(path).contentType("application/json").content(event)).andExpect(status().isUnauthorized());
      mvc.perform(post(path).header("Authorization", "Apikey " + config.webhookKey)
          .contentType("application/json").content(event)).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

      String detailPath = "/bank-accounts/" + config.bank + "/orders/" + remote;
      String transactionsPath = "/transactions?bank_account_id=" + config.bank + "&transfer_type=in&page=1&per_page=100";
      when(api.call("GET", detailPath, null, null)).thenReturn(mapper.valueToTree(Map.of("data", Map.of(
          "id", remote, "order_code", code, "amount", order.total(), "paid_amount", order.total(),
          "status", "Paid", "va", List.of(Map.of("va_number", va))))));
      when(api.call("GET", transactionsPath, null, null)).thenReturn(mapper.valueToTree(Map.of("data", List.of(Map.of(
          "id", UUID.randomUUID().toString(), "bank_account_id", config.bank, "va", va, "transfer_type", "in",
          "amount_in", order.total(), "amount_out", 0, "reference_number", reference)))));
      worker.tick();
      assertThat(db.queryForObject("SELECT status FROM order_payment WHERE order_id=?", String.class, order.id())).isEqualTo("PAID");
      assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_va_receipt WHERE order_id=?", Integer.class, order.id())).isEqualTo(1);
      assertThat(db.queryForObject("SELECT processed_at IS NOT NULL FROM sepay_va_webhook WHERE transaction_id=1001", Boolean.class)).isTrue();

      mvc.perform(post(path).header("Authorization", "Apikey " + config.webhookKey)
          .contentType("application/json").content(event)).andExpect(status().isOk());
      db.update("UPDATE sepay_va_order SET next_check=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
      worker.tick();
      verify(api, times(1)).call("GET", detailPath, null, null);
      verify(api, times(1)).call("GET", transactionsPath, null, null);
      verifyNoMoreInteractions(api);
      assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_va_refund WHERE order_id=?", Integer.class, order.id())).isZero();
      assertThat(db.queryForObject("SELECT status FROM shop_order WHERE id=?", String.class, order.id()))
          .isEqualTo(cancelBeforeTransfer ? "CANCELLED" : "PENDING");
    } finally {
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id=?", owner.id());
    }
  }
}
