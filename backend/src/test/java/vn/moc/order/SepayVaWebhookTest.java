package vn.moc.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
  @Autowired OrderDisputes disputes;
  @MockitoBean SepayVaApi api;

  private static org.springframework.test.web.servlet.request.RequestPostProcessor csrf() {
    return request -> {
      var cookies = new java.util.ArrayList<Cookie>();
      if (request.getCookies() != null) cookies.addAll(List.of(request.getCookies()));
      cookies.add(new Cookie("XSRF-TOKEN", "synthetic-csrf"));
      request.setCookies(cookies.toArray(Cookie[]::new));
      request.addHeader("X-XSRF-TOKEN", "synthetic-csrf");
      return request;
    };
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 0, 1})
  void adminReconcilesExpiredOrMissingWebhookAgainstProvider(int difference) throws Exception {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    db.update("DELETE FROM auth_attempt_window");
    var owner = auth.register("synthetic-manual-reconcile@test.local", UUID.randomUUID().toString(), "Sample");
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      long amount = order.total() + difference;
      String remote = UUID.randomUUID().toString();
      String va = "DEMO654321";
      String ref = "SYNTHETICREF";
      db.update("UPDATE sepay_va_order SET remote_id=?,va_number=? WHERE order_id=?", remote, va, id);
      String code = db.queryForObject("SELECT code FROM sepay_va_order WHERE order_id=?", String.class, id);
      if (difference == 0) {
        db.update("""
            INSERT INTO sepay_va_webhook(transaction_id,order_id,amount,reference,transaction_date,attempts)
            VALUES (2026,?,?,?,'',10)
            """, id, amount, ref);
      }

      worker.tick();
      verifyNoInteractions(api);
      String path = "/api/admin/orders/" + id + "/sepay-va";
      mvc.perform(post(path + "/reconcile").with(csrf())).andExpect(status().isUnauthorized());
      var login = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
          .content("{\"email\":\"admin@test.local\",\"password\":\"TestAdminOnly123!\"}"))
          .andExpect(status().isOk()).andReturn();
      Cookie admin = login.getResponse().getCookie("MOC_AUTH");
      for (int attempt = 0; attempt < 2; attempt++) {
        mvc.perform(post(path + "/reconcile").with(csrf()).cookie(admin)).andExpect(status().isNoContent());
      }
      mvc.perform(get(path).cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.reconciliationPending").value(true));
      verifyNoInteractions(api);

      String detail = "/bank-accounts/" + config.bank + "/orders/" + remote;
      String transactions = "/transactions?bank_account_id=" + config.bank + "&transfer_type=in&page=1&per_page=100";
      when(api.call("GET", detail, null, null)).thenThrow(new IllegalStateException("timeout"));
      db.update("UPDATE sepay_va_order SET lease_token='stale',next_check=now()-interval '1 minute' WHERE order_id=?",id);
      worker.tick();
      assertThat(store.row(id)).containsEntry("manual_check_pending",true).containsEntry("manual_failures",1);
      worker.tick();
      verify(api).call("GET", detail, null, null);
      reset(api);
      db.update("UPDATE sepay_va_order SET next_check=now() WHERE order_id=?",id);
      when(api.call("GET", detail, null, null)).thenReturn(mapper.valueToTree(Map.of("data", Map.of(
          "id", remote, "order_code", code, "amount", order.total(), "paid_amount", amount,
          "status", difference < 0 ? "Partially" : "Paid", "va", List.of(Map.of("va_number", va))))));
      when(api.call("GET", transactions, null, null)).thenReturn(mapper.valueToTree(Map.of("data", List.of(Map.of(
          "id", UUID.randomUUID().toString(), "bank_account_id", config.bank, "va", va, "transfer_type", "in",
          "amount_in", amount, "amount_out", 0, "reference_number", ref)))));
      worker.tick();
      worker.tick();
      verify(api).call("GET", detail, null, null);
      verify(api).call("GET", transactions, null, null);
      verifyNoMoreInteractions(api);
      mvc.perform(get(path).cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.reconciliationPending").value(false))
          .andExpect(jsonPath("$.paid_amount").value(amount));
      assertThat(db.queryForObject("SELECT status FROM order_payment WHERE order_id=?", String.class, id))
          .isEqualTo(difference == 0 ? "PAID" : "UNPAID");
      assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_va_receipt WHERE order_id=?", Integer.class, id)).isEqualTo(1);
      if (difference == 0) {
        assertThat(db.queryForObject("SELECT processed_at IS NOT NULL FROM sepay_va_webhook WHERE transaction_id=2026", Boolean.class)).isTrue();
      } else {
        assertThat(orderRepository.list(null, null, 25, true)).extracting(OrderView::id).contains(id);
      }
      if (difference > 0) {
        mvc.perform(get(path).cookie(admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.externalRefundDue").value(difference));
        String recorded = mapper.writeValueAsString(Map.of("amount", difference,
            "reference", "SYNTHETIC-REFUND-01", "note", "Synthetic refund verified"));
        for (int attempt = 0; attempt < 2; attempt++) {
          mvc.perform(post(path + "/external-refund").with(csrf()).cookie(admin)
              .contentType("application/json").content(recorded)).andExpect(status().isNoContent());
        }
        assertThat(orderRepository.get(id, owner.id()).payment().status()).isEqualTo("PAID");
        assertThat(orderRepository.list(null, null, 25, true)).extracting(OrderView::id).doesNotContain(id);
        assertThat(db.queryForObject("SELECT refunded_amount FROM sepay_va_order WHERE order_id=?", Long.class, id))
            .isEqualTo((long) difference);
      }
    } finally {
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id=?", owner.id());
    }
  }

  @Test
  void customerCancellationDuringPickupRefundRetriesWithSameKeyAndWaitsForProviderConfirmation() {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    var owner = auth.register("synthetic-refund-owner@test.local", UUID.randomUUID().toString(), "Sample");
    var courier = auth.register("synthetic-refund-shipper@test.local", UUID.randomUUID().toString(), "Sample");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE id=?", courier.id());
    long admin = db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1", Long.class);
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      String remote = UUID.randomUUID().toString();
      String transaction = "123456";
      db.update("UPDATE sepay_va_order SET remote_id=? WHERE order_id=?", remote, id);
      store.received(id, order.total(), List.of(Map.of("id", transaction, "amount", order.total())));
      db.update("UPDATE shop_order SET status='CONFIRMED' WHERE id=?", id);
      db.update("INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status) VALUES(?,?,?,'ASSIGNED')",
          id, courier.id(), admin);
      cancellations.cancel(id, owner.id());
      cancellations.cancel(id, owner.id());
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
  @ValueSource(strings = {"PENDING", "CONFIRMED", "ASSIGNED", "PARTIAL", "EXCESS", "VERIFYING", "DISPUTED",
      "LEFT_WAREHOUSE", "OUT_FOR_DELIVERY"})
  void customerCancelsFullyPaidOrderOnlyBeforeItLeavesTheWarehouse(String stage) {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    var owner = auth.register("synthetic-paid-cancel@test.local", UUID.randomUUID().toString(), "Sample");
    var courier = auth.register("synthetic-paid-courier@test.local", UUID.randomUUID().toString(), "Sample");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE id=?", courier.id());
    long admin = db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1", Long.class);
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      long paid = order.total() + (stage.equals("PARTIAL") ? -1 : stage.equals("EXCESS") ? 1 : 0);
      db.update("UPDATE sepay_va_order SET remote_id=? WHERE order_id=?", UUID.randomUUID().toString(), id);
      store.received(id, paid, List.of(Map.of("id", "778899", "amount", paid)));
      if (List.of("CONFIRMED", "ASSIGNED", "LEFT_WAREHOUSE", "OUT_FOR_DELIVERY").contains(stage))
        db.update("UPDATE shop_order SET status='CONFIRMED' WHERE id=?", id);
      if (List.of("ASSIGNED", "LEFT_WAREHOUSE", "OUT_FOR_DELIVERY").contains(stage))
        db.update("INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status) VALUES(?,?,?,?)",
            id, courier.id(), admin, stage.equals("OUT_FOR_DELIVERY") ? stage : "ASSIGNED");
      if (stage.equals("LEFT_WAREHOUSE"))
        db.update("INSERT INTO order_delivery_event(order_id,actor_id,action) VALUES(?,?,'OUT_FOR_DELIVERY')",
            id, courier.id());
      if (stage.equals("VERIFYING")) db.update("""
          INSERT INTO sepay_va_webhook(transaction_id,order_id,amount,reference,transaction_date)
          VALUES (778900,?,1,'SYNTHETIC','')
          """, id);
      if (stage.equals("DISPUTED"))
        db.update("INSERT INTO order_dispute(order_id,kind,note) VALUES(?,'PAYMENT','Synthetic dispute')", id);

      if (List.of("PENDING", "CONFIRMED", "ASSIGNED").contains(stage)) {
        cancellations.cancel(id, owner.id());
        cancellations.cancel(id, owner.id());
        var cancelled = orderRepository.get(id, owner.id());
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.refundStatus()).isEqualTo("PENDING");
        assertThat(db.queryForList("SELECT amount FROM sepay_va_refund WHERE order_id=?", Long.class, id))
            .containsExactly(order.total());
        assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
      } else {
        assertThatThrownBy(() -> cancellations.cancel(id, owner.id()))
            .isInstanceOf(vn.moc.common.ApiException.class);
        assertThat(orderRepository.get(id, owner.id()).status()).isNotEqualTo("CANCELLED");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_va_refund WHERE order_id=?", Integer.class, id)).isZero();
        assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
      }
      verifyNoInteractions(api);
    } finally {
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id IN (?,?)", courier.id(), owner.id());
    }
  }

  @Test
  void manualRefundRequiresFailedAutomaticRefundAndKeepsBankDetailsPrivate() {
    db.update("TRUNCATE shop_order CASCADE");
    var owner = auth.register("synthetic-manual-refund@test.local", UUID.randomUUID().toString(), "Sample");
    var admin = db.queryForObject("SELECT id,email,name FROM app_user WHERE role='ADMIN' LIMIT 1",
        (rs, n) -> new CurrentUser(rs.getLong(1), rs.getString(2), rs.getString(3), "ADMIN"));
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      db.update("UPDATE sepay_va_order SET remote_id=? WHERE order_id=?", UUID.randomUUID().toString(), id);
      store.received(id, order.total(), List.of(Map.of("id", "554545", "amount", order.total())));
      cancellations.cancelByAdmin(id, admin.id(), "Synthetic test");
      var customerScope = new OrderDisputes.Scope(id, owner, null, OrderDisputes.Audience.CUSTOMER);
      var adminScope = new OrderDisputes.Scope(id, admin, null, OrderDisputes.Audience.ADMIN);
      var staffScope = new OrderDisputes.Scope(id, admin, null, OrderDisputes.Audience.EMPLOYEE);
      disputes.open(customerScope, OrderDisputes.Kind.REFUND, "Khách báo chưa nhận tiền", null);
      long dispute = disputes.list(customerScope).get(0).id();
      assertThatThrownBy(() -> disputes.decide(adminScope, dispute, true, "Kiểm tra", null))
          .isInstanceOf(vn.moc.common.ApiException.class);
      db.update("UPDATE sepay_va_refund SET status='failed' WHERE order_id=?", id);
      disputes.decide(adminScope, dispute, true, "Cần hoàn thủ công", null);
      disputes.bankDetails(customerScope, dispute, "Ngân hàng thử nghiệm", "00001234", "Sample");
      assertThat(db.queryForList("""
          SELECT kind FROM order_notification WHERE order_id=? AND audience='ADMIN'
            AND kind IN ('DISPUTE_REFUND','REFUND_BANK_SUBMITTED') ORDER BY id
          """, String.class, id)).containsExactly("DISPUTE_REFUND", "REFUND_BANK_SUBMITTED");
      assertThat(disputes.list(staffScope).get(0).accountNumber()).isNull();
      assertThat(disputes.list(adminScope).get(0).refundDue()).isEqualTo(order.total());
      disputes.completeRefund(adminScope, dispute, order.total(), "SYNTHETIC-REFUND-01", "Đã chuyển", new byte[]{1});
      assertThat(orderRepository.get(id, owner.id()).refundStatus()).isEqualTo("REFUNDED");
      assertThat(disputes.list(adminScope).get(0).accountNumber()).isNull();
      assertThat(disputes.list(customerScope).get(0).evidence()).anyMatch(OrderDisputes.Evidence::hasPhoto);
    } finally {
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id=?", owner.id());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void receivingWebhookRacesSafelyWithCancellationOrExpiry(boolean expire) throws Exception {
    db.update("TRUNCATE shop_order CASCADE");
    db.update("UPDATE product SET stock=30 WHERE id=1");
    var owner = auth.register("synthetic-racing-transfer@test.local", UUID.randomUUID().toString(), "Sample");
    var pool = Executors.newFixedThreadPool(2);
    try {
      var order = orders.place(owner.id(), new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
      long id = order.id();
      String va = "DEMORACE";
      db.update("UPDATE sepay_va_order SET va_number=? WHERE order_id=?", va, id);
      db.update("UPDATE shop_order SET payment_expires_at=CURRENT_TIMESTAMP-INTERVAL '1 day' WHERE id=?", id);
      var start = new CountDownLatch(1);
      var webhook = pool.submit(() -> {
        start.await();
        store.acceptWebhook(config.bank,
            new SepayVaWebhookController.Transfer(9876L, "in", va, null, order.total(), "DEMOREF", null));
        return null;
      });
      var cancel = pool.submit(() -> {
        start.await();
        if (expire) cancellations.expire(id);
        else {
          try {
            cancellations.cancel(id, owner.id());
          } catch (vn.moc.common.ApiException conflict) {
            assertThat(conflict.status.value()).isEqualTo(400);
          }
        }
        return null;
      });
      start.countDown();
      webhook.get(10, TimeUnit.SECONDS);
      cancel.get(10, TimeUnit.SECONDS);
      String state = orderRepository.get(id, owner.id()).status();
      assertThat(state).isIn("CANCELLED", "PENDING");
      assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class))
          .isEqualTo(state.equals("CANCELLED") ? 30 : 29);
      assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_va_webhook WHERE order_id=?", Integer.class, id))
          .isEqualTo(1);
      store.received(id, order.total(), List.of(Map.of("id", "SYNTHETIC-RACE", "amount", order.total())));
      assertThat(orderRepository.get(id, owner.id()).status()).isEqualTo(state);
      if (state.equals("CANCELLED")) {
        assertThat(orderRepository.list(null, null, 25, true)).extracting(OrderView::id).contains(id);
      }
    } finally {
      pool.shutdownNow();
      db.update("TRUNCATE shop_order CASCADE");
      db.update("DELETE FROM app_user WHERE id=?", owner.id());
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
