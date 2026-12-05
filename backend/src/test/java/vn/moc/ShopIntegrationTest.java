package vn.moc;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.order.*;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
class ShopIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcTemplate db;
  @Autowired OrderService orders;
  @Autowired OrderCancellationService cancellations;
  Cookie customer;

  // Exercise the production double-submit cookie repository, without replacing it
  // with Spring Security Test's session-based test repository.
  private static org.springframework.test.web.servlet.request.RequestPostProcessor csrf() {
    return request -> {
      String token = "test-csrf-token";
      var cookies = new java.util.ArrayList<Cookie>();
      if (request.getCookies() != null)
        cookies.addAll(java.util.Arrays.asList(request.getCookies()));
      cookies.add(new Cookie("XSRF-TOKEN", token));
      request.setCookies(cookies.toArray(Cookie[]::new));
      request.addHeader("X-XSRF-TOKEN", token);
      return request;
    };
  }

  @BeforeEach
  void setup() throws Exception {
    db.update("TRUNCATE shop_order, stock_receipt CASCADE");
    db.update("DELETE FROM skin_profile");
    db.update("DELETE FROM auth_session");
    db.update("DELETE FROM auth_attempt_window");
    db.update("DELETE FROM app_user WHERE role<>'ADMIN'");
    db.update("UPDATE product SET stock=30,active=TRUE");
    customer = register("customer@test.local");
  }

  Cookie register(String email) throws Exception {
    var result =
        mvc.perform(
                post("/api/auth/register")
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        mapper.writeValueAsString(
                            Map.of(
                                "email", email, "password", "Customer123!", "name", "Khách hàng"))))
            .andExpect(status().isCreated())
            .andReturn();
    String header = result.getResponse().getHeader("Set-Cookie");
    assertThat(header).contains("HttpOnly");
    return new Cookie("MOC_AUTH", header.split(";", 2)[0].split("=", 2)[1]);
  }

  Cookie admin() throws Exception {
    var r =
        mvc.perform(
                post("/api/auth/login")
                    .with(csrf())
                    .contentType("application/json")
                    .content("{\"email\":\"admin@test.local\",\"password\":\"TestAdminOnly123!\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return new Cookie(
        "MOC_AUTH", r.getResponse().getHeader("Set-Cookie").split(";", 2)[0].split("=", 2)[1]);
  }

  @Test
  @Transactional
  void homepageAdvertisementFollowsScheduleAndVisibility() throws Exception {
    String publicPath = "/api/advertisements/current";
    String adminPath = "/api/admin/advertisements";
    var now = db.queryForObject("SELECT CURRENT_TIMESTAMP", (row, index) -> row.getObject(1, OffsetDateTime.class));
    var first = Map.of("productId", 1, "advertisedPrice", 123000,
        "startsAt", now.minusHours(1).toString(), "endsAt", now.plusHours(1).toString());
    var later = Map.of("productId", 2, "advertisedPrice", 99000,
        "startsAt", now.plusMinutes(5).toString(), "endsAt", now.plusHours(2).toString());
    long sellingPrice = db.queryForObject("SELECT price FROM product WHERE id=1", Long.class);
    var staff = admin();

    mvc.perform(get(publicPath)).andExpect(status().isNoContent());
    mvc.perform(get(adminPath)).andExpect(status().isUnauthorized());
    mvc.perform(post(adminPath).cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(first))).andExpect(status().isForbidden());

    mvc.perform(post(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(first)))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE"));
    var scheduled = mvc.perform(post(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(later)))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("UPCOMING"))
        .andReturn();
    long id = mapper.readTree(scheduled.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(get(publicPath)).andExpect(status().isOk())
        .andExpect(jsonPath("$.productId").value(1)).andExpect(jsonPath("$.advertisedPrice").value(123000))
        .andExpect(jsonPath("$.sellingPrice").value(sellingPrice));

    var input = new HashMap<String, Object>(later);
    input.put("endsAt", later.get("startsAt"));
    mvc.perform(put(adminPath + "/" + id).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(input))).andExpect(status().isBadRequest());
    input.put("startsAt", now.toString());
    input.put("endsAt", later.get("endsAt"));
    mvc.perform(put(adminPath + "/" + id).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(input))).andExpect(status().isOk());
    mvc.perform(get(publicPath)).andExpect(jsonPath("$.productId").value(2));

    db.update("UPDATE product SET active=FALSE WHERE id=2");
    mvc.perform(get(publicPath)).andExpect(jsonPath("$.productId").value(1));
    db.update("UPDATE product_advertisement SET ends_at=CURRENT_TIMESTAMP WHERE product_id=1");
    mvc.perform(get(publicPath)).andExpect(status().isNoContent());
  }

  @Test
  void authCookieCarriesJwtClaims() throws Exception {
    var me = mvc.perform(get("/api/auth/me").cookie(customer))
        .andExpect(status().isOk()).andReturn().getResponse();
    String[] segments = customer.getValue().split("\\.", -1);
    assertThat(segments.length).isEqualTo(3);
    var header = mapper.readTree(Base64.getUrlDecoder().decode(segments[0]));
    var claims = mapper.readTree(Base64.getUrlDecoder().decode(segments[1]));
    assertThat(header.path("alg").asText()).isEqualTo("HS256");
    assertThat(claims.path("sub").asText()).isEqualTo(mapper.readTree(me.getContentAsString()).path("id").asText());
    assertThat(claims.path("role").asText()).isEqualTo("CUSTOMER");
    assertThat(claims.path("iss").asText()).isEqualTo("moc-api");
    var audience = claims.path("aud");
    assertThat(audience.isArray() ? audience.path(0).asText() : audience.asText()).isEqualTo("moc-web");
    assertThat(claims.path("jti").asText().isBlank()).isFalse();
    assertThat(claims.path("iat").asLong()).isPositive();
    assertThat(claims.path("exp").asLong() - claims.path("iat").asLong()).isEqualTo(604800);
    assertThat(claims.path("exp").asLong()).isGreaterThan(Instant.now().getEpochSecond());
    assertThat(claims.has("email")).isFalse();
    assertThat(claims.has("name")).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"HCM", "OTHER"})
  void exchangeChecksPriceAndReservesSelectedReplacementOnce(String zone) throws Exception {
    int purchasedQuantity = "HCM".equals(zone) ? 2 : 1;
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var originalPricing = db.queryForMap("SELECT list_price,discount_percent FROM product WHERE id=2");
    long replacementBudget = db.queryForObject("SELECT SUM(price) FROM product WHERE id IN (1,5)", Long.class);
    OrderView order;
    db.update("UPDATE product SET list_price=?,discount_percent=0 WHERE id=2", replacementBudget);
    try {
      order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "COD", List.of(new OrderInput.Line(2, purchasedQuantity)), zone, null, null));
    } finally {
      db.update("UPDATE product SET list_price=?,discount_percent=? WHERE id=2",
          originalPricing.get("list_price"), originalPricing.get("discount_percent"));
    }
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    String path = "/api/orders/" + order.id();
    Cookie outsider = register("exchange-outsider@test.local");
    mvc.perform(get(path + "/exchanges").cookie(outsider)).andExpect(status().isNotFound());
    mvc.perform(post(path + "/returns").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("reason", "Legacy flow check")))).andExpect(status().isNotFound());

    var contact = Map.of("recipient", "Exchange Contact", "phone", "0901234567", "address", "Synthetic exchange address");
    var request = Map.of("requestKey", UUID.randomUUID(), "items", List.of(Map.of("productId", 2, "quantity", 1, "replacementProductId", 1, "secondReplacementProductId", 5)),
        "reason", "Synthetic exchange request", "contact", contact);
    byte[] video = {0, 0, 0, 0, 'f', 't', 'y', 'p', 0, 0, 0, 0, 0, 0, 0, 0};
    var missingContact = new HashMap<>(request);
    missingContact.remove("contact");
    mvc.perform(multipart(path + "/exchanges")
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(missingContact)))
        .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest());
    var higherPrice = Map.of("requestKey", UUID.randomUUID(), "reason", "Synthetic invalid replacement", "contact", contact,
        "items", List.of(Map.of("productId", 2, "quantity", 1, "replacementProductId", 1, "secondReplacementProductId", 6)));
    mvc.perform(multipart(path + "/exchanges")
        .file(new org.springframework.mock.web.MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(higherPrice)))
        .file(new org.springframework.mock.web.MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(multipart(path + "/exchanges")
          .file(new org.springframework.mock.web.MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(request)))
          .file(new org.springframework.mock.web.MockMultipartFile("files", "example.mp4", "video/mp4", video))
          .cookie(customer).with(csrf())).andExpect(status().isOk())
          .andExpect(jsonPath("$.requests.length()").value(1)).andExpect(jsonPath("$.requests[0].status").value("REQUESTED"))
          .andExpect(jsonPath("$.requests[0].contact.recipient").value(contact.get("recipient")));
    }
    long exchange = db.queryForObject("SELECT id FROM order_exchange WHERE order_id=?", Long.class, order.id());
    String returnLabel = "/api/exchanges/" + exchange + "/return-label";
    String adminPath = "/api/admin/exchanges/" + exchange;
    Cookie staff = admin();
    mvc.perform(get(adminPath)).andExpect(status().isUnauthorized());
    mvc.perform(get(adminPath).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/exchanges/" + Long.MAX_VALUE).cookie(staff)).andExpect(status().isNotFound());
    mvc.perform(get(adminPath).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(exchange))
        .andExpect(jsonPath("$.orderId").value(order.id()))
        .andExpect(jsonPath("$.status").value("REQUESTED"))
        .andExpect(jsonPath("$.contact.address").value(contact.get("address")))
        .andExpect(jsonPath("$.lines[0].productId").value(2))
        .andExpect(jsonPath("$.evidence[0].id").isNumber());
    var approval = mapper.writeValueAsString(Map.of("status", "APPROVED"));
    var rejection = mapper.writeValueAsString(Map.of("status", "REJECTED", "note", "Synthetic inspection result"));
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("status", "REJECTED"))))
        .andExpect(status().isBadRequest());
    mvc.perform(get(returnLabel).cookie(customer)).andExpect(status().isBadRequest());
    String pickupEmail = "exchange-pickup@test.local";
    String otherPickupEmail = "exchange-other-pickup@test.local";
    Cookie pickupShipper = register(pickupEmail);
    Cookie otherPickupShipper = register(otherPickupEmail);
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email IN (?,?)", pickupEmail, otherPickupEmail);
    long pickupShipperId = db.queryForObject("SELECT id FROM app_user WHERE email=?", Long.class, pickupEmail);
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    LocalDate pickupDate = today.plusDays(1);
    String pickupAssignment = mapper.writeValueAsString(Map.of("shipperId", pickupShipperId, "pickupDate", pickupDate.toString()));
    LocalDate requestDate = today.minusDays(2);
    db.update("UPDATE order_exchange SET requested_at=CAST(? AS timestamptz) WHERE id=?",
        requestDate.minusDays(1) + "T18:00:00Z", exchange);
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json").content(approval))
          .andExpect(status().isNoContent());
    }
    mvc.perform(get(adminPath).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("APPROVED"))
        .andExpect(jsonPath("$.decisionNote").doesNotExist());
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json").content(rejection))
        .andExpect(status().isBadRequest());
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].returnPickupDate").value(requestDate.toString()));
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", pickupShipperId, "pickupDate", requestDate.minusDays(1).toString()))))
        .andExpect(status().isBadRequest());
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("shipperId", pickupShipperId))))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(exchange))
        .andExpect(jsonPath("$[0].orderId").value(order.id()))
        .andExpect(jsonPath("$[0].recipient").value(contact.get("recipient")))
        .andExpect(jsonPath("$[0].phone").value(contact.get("phone")))
        .andExpect(jsonPath("$[0].address").value(contact.get("address")))
        .andExpect(jsonPath("$[0].returnPickupDate").value(requestDate.toString()));
    var revisedPickupDate = pickupDate.plusDays(1);
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", pickupShipperId, "pickupDate", revisedPickupDate.toString()))))
        .andExpect(status().isNoContent());
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].returnPickupDate").value(revisedPickupDate.toString()));
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].returnPickupDate").value(revisedPickupDate.toString()));
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get(returnLabel).cookie(outsider)).andExpect(status().isNotFound());
    mvc.perform(get(adminPath + "/replacement-label").cookie(customer)).andExpect(status().isForbidden());
    var returnPdf = mvc.perform(get(returnLabel).cookie(customer)).andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf")).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"MV-TR-" + exchange + ".pdf\""))
        .andReturn().getResponse().getContentAsByteArray();
    var replacementPdf = mvc.perform(get(adminPath + "/replacement-label").cookie(staff)).andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf")).andReturn().getResponse().getContentAsByteArray();
    try (var returned = Loader.loadPDF(returnPdf); var replacement = Loader.loadPDF(replacementPdf)) {
      var stripper = new PDFTextStripper();
      String returnText = stripper.getText(returned);
      String replacementText = stripper.getText(replacement);
      assertThat(returnText).contains("Mộc Shipping", "MV-TR-" + exchange, "GỬI HÀNG TRẢ", "REVERSE",
          "1 × Serum cấp ẩm Dew Drops", "0 ₫", contact.get("phone"), contact.get("address"))
          .containsPattern("(?s)NGƯỜI NHẬN.*Kho Mộc.*NGƯỜI GỬI.*Exchange Contact");
      assertThat(replacementText).contains("Mộc Shipping", "MV-TH-" + exchange, "GỬI HÀNG THAY THẾ",
          "1 × Sữa rửa mặt Daily Balance", "1 × Gel dưỡng Fresh Leaf", "0 ₫", contact.get("phone"), contact.get("address"))
          .containsPattern("(?s)NGƯỜI NHẬN.*Exchange Contact.*NGƯỜI GỬI.*Kho Mộc");
    }
    db.update("UPDATE order_exchange SET contact_recipient=NULL,contact_phone=NULL,contact_address=NULL WHERE id=?", exchange);
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].recipient").value("Sample"))
        .andExpect(jsonPath("$[0].address").value("Synthetic delivery address"));
    String cancelPath = path + "/exchanges/" + exchange + "/cancel";
    mvc.perform(post(cancelPath).cookie(outsider).with(csrf())).andExpect(status().isNotFound());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(cancelPath).cookie(customer).with(csrf())).andExpect(status().isOk())
          .andExpect(jsonPath("$.requests[0].status").value("CANCELLED"));
    }
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=5", Integer.class)).isEqualTo(30);
    mvc.perform(get(returnLabel).cookie(customer)).andExpect(status().isBadRequest());
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(content().json("[]"));

    var secondRequest = new HashMap<String, Object>(request);
    secondRequest.put("requestKey", UUID.randomUUID());
    mvc.perform(multipart(path + "/exchanges")
        .file(new org.springframework.mock.web.MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(secondRequest)))
        .file(new org.springframework.mock.web.MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isOk());
    long nextExchange = db.queryForObject("SELECT MAX(id) FROM order_exchange WHERE order_id=?", Long.class, order.id());
    adminPath = "/api/admin/exchanges/" + nextExchange;
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json").content(approval))
        .andExpect(status().isNoContent());
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf())
        .contentType("application/json").content(pickupAssignment)).andExpect(status().isNoContent());
    String pickupPath = "/api/shipper/exchange-pickups/" + nextExchange + "/complete";
    String handoffPhotos = adminPath + "/handoff-photos";
    var picture = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(12, 8, BufferedImage.TYPE_INT_RGB), "PNG", picture);
    var photo = new MockMultipartFile("photo", "handoff.png", "image/png", picture.toByteArray());
    var corrupt = new MockMultipartFile("photo", "invalid.png", "image/png", new byte[]{1, 2, 3});
    mvc.perform(multipart(pickupPath).file(photo).cookie(otherPickupShipper).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(multipart(pickupPath).cookie(pickupShipper).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(multipart(pickupPath).file(corrupt).cookie(pickupShipper).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("status", "PICKED_UP", "note", "Synthetic manual pickup"))))
        .andExpect(status().isBadRequest());
    mvc.perform(get(handoffPhotos + "/pickup").cookie(staff)).andExpect(status().isNotFound());
    mvc.perform(multipart(pickupPath).file(photo).cookie(pickupShipper).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(multipart(pickupPath).file(photo).cookie(pickupShipper).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json").content(rejection))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Chỉ từ chối đổi hàng sau khi đã nhận và kiểm tra hàng hoàn"));
    mvc.perform(get(handoffPhotos + "/pickup").cookie(staff)).andExpect(status().isOk())
        .andExpect(content().contentType("image/jpeg"));
    mvc.perform(get(handoffPhotos + "/pickup").cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf())
        .contentType("application/json").content(pickupAssignment)).andExpect(status().isBadRequest());
    mvc.perform(post(path + "/exchanges/" + nextExchange + "/cancel").cookie(customer).with(csrf()))
        .andExpect(status().isBadRequest());
    long replacementShipperId = db.queryForObject("SELECT id FROM app_user WHERE email=?", Long.class, otherPickupEmail);
    String replacementPath = adminPath + "/replacement-delivery";
    String replacementAssignment = mapper.writeValueAsString(Map.of("shipperId", replacementShipperId));
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(replacementAssignment)).andExpect(status().isBadRequest());
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("status", "INSPECTED", "note", "Synthetic inspection"))))
        .andExpect(status().isNoContent());
    LocalDate replacementFrom = today.plusDays("HCM".equals(zone) ? 1 : 3);
    LocalDate replacementBy = replacementFrom.plusDays(1);
    mvc.perform(get("/api/admin/exchanges").cookie(staff).param("status", "APPROVED"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].replacementDefaultEta.etaFrom").value(replacementFrom.toString()))
        .andExpect(jsonPath("$[0].replacementDefaultEta.promisedDate").value(replacementBy.toString()));
    mvc.perform(patch(adminPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("status", "COMPLETED", "note", "Synthetic replacement dispatched"))))
        .andExpect(status().isBadRequest());
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(replacementAssignment)).andExpect(status().isNoContent());
    LocalDate revisedReplacementEta = replacementBy.plusDays(2);
    var etaChange = new HashMap<String, Object>(Map.of("shipperId", replacementShipperId, "date", revisedReplacementEta.toString()));
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(etaChange))).andExpect(status().isBadRequest());
    etaChange.put("reason", "Synthetic reschedule");
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(etaChange))).andExpect(status().isNoContent());
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(replacementAssignment)).andExpect(status().isNoContent());
    String deliveriesPath = "/api/shipper/exchange-deliveries";
    mvc.perform(get(deliveriesPath).cookie(pickupShipper)).andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get(deliveriesPath).cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(nextExchange))
        .andExpect(jsonPath("$[0].recipient").value(contact.get("recipient")))
        .andExpect(jsonPath("$[0].phone").value(contact.get("phone")))
        .andExpect(jsonPath("$[0].address").value(contact.get("address")))
        .andExpect(jsonPath("$[0].etaFrom").value(replacementFrom.toString()))
        .andExpect(jsonPath("$[0].promisedDate").value(replacementBy.toString()))
        .andExpect(jsonPath("$[0].revisedEta").value(revisedReplacementEta.toString()));
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].status").value("APPROVED"))
        .andExpect(jsonPath("$.requests[0].replacementSchedule.etaFrom").value(replacementFrom.toString()))
        .andExpect(jsonPath("$.requests[0].replacementSchedule.promisedDate").value(replacementBy.toString()))
        .andExpect(jsonPath("$.requests[0].replacementSchedule.revisedEta").value(revisedReplacementEta.toString()));
    String replacementReview = mapper.writeValueAsString(Map.of("productId", 5, "rating", 5, "content", "Synthetic replacement review"));
    mvc.perform(get(path + "/after-sale").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewProducts.length()").value(1))
        .andExpect(jsonPath("$.reviewProducts[0].productId").value(2));
    mvc.perform(post(path + "/reviews").cookie(customer).with(csrf()).contentType("application/json").content(replacementReview))
        .andExpect(status().isBadRequest());
    String completeReplacementPath = deliveriesPath + "/" + nextExchange + "/complete";
    mvc.perform(multipart(completeReplacementPath).file(photo).cookie(pickupShipper).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(multipart(completeReplacementPath).cookie(otherPickupShipper).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(multipart(completeReplacementPath).file(corrupt).cookie(otherPickupShipper).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(get(handoffPhotos + "/delivery").cookie(staff)).andExpect(status().isNotFound());
    mvc.perform(multipart(completeReplacementPath).file(photo).cookie(otherPickupShipper).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(multipart(completeReplacementPath).file(photo).cookie(otherPickupShipper).with(csrf()))
        .andExpect(status().isNoContent());
    mvc.perform(get(handoffPhotos + "/delivery").cookie(staff)).andExpect(status().isOk())
        .andExpect(content().contentType("image/jpeg"));
    mvc.perform(put(replacementPath).cookie(staff).with(csrf())
        .contentType("application/json").content(replacementAssignment)).andExpect(status().isBadRequest());
    mvc.perform(get(deliveriesPath).cookie(otherPickupShipper)).andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].status").value("COMPLETED"))
        .andExpect(jsonPath("$.requests[0].hasPickupPhoto").value(true))
        .andExpect(jsonPath("$.requests[0].hasDeliveryPhoto").value(true))
        .andExpect(jsonPath("$.requests[0].returnPickedUpAt").isNotEmpty())
        .andExpect(jsonPath("$.requests[0].returnShipperId").value(pickupShipperId))
        .andExpect(jsonPath("$.requests[0].returnInspectedAt").isNotEmpty())
        .andExpect(jsonPath("$.requests[0].replacementSchedule.deliveredAt").isNotEmpty())
        .andExpect(jsonPath("$.requests[0].lines[0].replacementProductId").value(1))
        .andExpect(jsonPath("$.requests[0].lines[0].secondReplacementProductId").value(5))
        .andExpect(jsonPath("$.requests[0].lines[0].originalImage.sku").value("MOC-SE-001"))
        .andExpect(jsonPath("$.requests[0].lines[0].replacementImage.sku").value("MOC-CL-001"))
        .andExpect(jsonPath("$.requests[0].lines[0].secondReplacementImage.sku").value("MOC-MO-002"))
        .andExpect(jsonPath("$.eligibleItems.length()").value(purchasedQuantity + 1));
    mvc.perform(get(path + "/after-sale").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewProducts.length()").value(purchasedQuantity + 1))
        .andExpect(jsonPath("$.reviewProducts[0].productId").value(1))
        .andExpect(jsonPath("$.reviewProducts[0].productName").value("Sữa rửa mặt Daily Balance"))
        .andExpect(jsonPath("$.reviewProducts[" + purchasedQuantity + "].productId").value(5));
    String originalReview = mapper.writeValueAsString(Map.of("productId", 2, "rating", 5, "content", "Synthetic original review"));
    mvc.perform(post(path + "/reviews").cookie(customer).with(csrf()).contentType("application/json").content(originalReview))
        .andExpect(purchasedQuantity == 2 ? status().isOk() : status().isBadRequest());
    mvc.perform(post(path + "/reviews").cookie(outsider).with(csrf()).contentType("application/json").content(replacementReview))
        .andExpect(status().isNotFound());
    mvc.perform(post(path + "/reviews").cookie(customer).with(csrf()).contentType("application/json").content(replacementReview))
        .andExpect(status().isOk());
    mvc.perform(post(path + "/reviews").cookie(customer).with(csrf()).contentType("application/json").content(replacementReview))
        .andExpect(status().isOk());
    mvc.perform(get("/api/products/5/verified-reviews")).andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].content").value("Synthetic replacement review"));
    mvc.perform(get("/api/admin/exchanges").cookie(staff).param("status", "COMPLETED"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].lines[0].replacementImage.sku").value("MOC-CL-001"));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=2", Integer.class)).isEqualTo(30 - purchasedQuantity);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=5", Integer.class)).isEqualTo(29);

    db.update("UPDATE shop_order SET delivered_at=CURRENT_TIMESTAMP-INTERVAL '8 days' WHERE id=?", order.id());
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.exchangeDeadline").isNotEmpty())
        .andExpect(jsonPath("$.exchangeWindowDays").value(7))
        .andExpect(jsonPath("$.exchangeWindowMinutes").doesNotExist())
        .andExpect(jsonPath("$.exchangeExpired").value(false))
        .andExpect(jsonPath("$.eligibleItems.length()").value(2))
        .andExpect(jsonPath("$.eligibleItems[0].sourceExchangeId").value(nextExchange))
        .andExpect(jsonPath("$.eligibleItems[1].productId").value(5))
        .andExpect(jsonPath("$.eligibleItems[1].sourceExchangeId").value(nextExchange))
        .andExpect(jsonPath("$.eligibleItems[1].exchangeDeadline").isNotEmpty())
        .andExpect(jsonPath("$.requests[0].status").value("COMPLETED"));
    secondRequest.put("requestKey", UUID.randomUUID());
    mvc.perform(multipart(path + "/exchanges")
        .file(new org.springframework.mock.web.MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(secondRequest)))
        .file(new org.springframework.mock.web.MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest());

    var followUp = new HashMap<String, Object>(Map.of("requestKey", UUID.randomUUID(), "reason", "Synthetic repeat exchange", "contact", contact,
        "items", List.of(Map.of("productId", 5, "quantity", 1, "sourceExchangeId", nextExchange))));
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(multipart(path + "/exchanges")
          .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(followUp)))
          .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
          .cookie(customer).with(csrf())).andExpect(status().isOk())
          .andExpect(jsonPath("$.requests.length()").value(3))
          .andExpect(jsonPath("$.requests[0].lines[0].sourceExchangeId").value(nextExchange));
    }
    long followUpId = db.queryForObject("SELECT MAX(id) FROM order_exchange WHERE order_id=?", Long.class, order.id());
    String followUpPath = "/api/admin/exchanges/" + followUpId;
    for (String status : List.of("APPROVED", "PICKED_UP", "INSPECTED")) {
      mvc.perform(patch(followUpPath).cookie(staff).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("status", status, "note", "Synthetic repeat exchange"))))
          .andExpect(status().isNoContent());
    }
    mvc.perform(put(followUpPath + "/replacement-delivery").cookie(staff).with(csrf())
        .contentType("application/json").content(replacementAssignment)).andExpect(status().isNoContent());
    mvc.perform(multipart(deliveriesPath + "/" + followUpId + "/complete").file(photo).cookie(otherPickupShipper).with(csrf()))
        .andExpect(status().isNoContent());
    db.update("UPDATE order_exchange SET completed_at=CURRENT_TIMESTAMP-INTERVAL '8 days' WHERE id=?", nextExchange);
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.exchangeExpired").value(false))
        .andExpect(jsonPath("$.eligibleItems.length()").value(1))
        .andExpect(jsonPath("$.eligibleItems[0].productId").value(5))
        .andExpect(jsonPath("$.eligibleItems[0].sourceExchangeId").value(followUpId));
    var followUpCompletedAt = db.queryForObject("SELECT completed_at FROM order_exchange WHERE id=?",
        OffsetDateTime.class, followUpId);
    db.update("UPDATE order_exchange SET completed_at=CURRENT_TIMESTAMP-INTERVAL '8 days' WHERE id=?", followUpId);
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.exchangeExpired").value(true))
        .andExpect(jsonPath("$.eligibleItems").isEmpty());
    followUp.put("requestKey", UUID.randomUUID());
    followUp.put("items", List.of(Map.of("productId", 5, "quantity", 1, "sourceExchangeId", followUpId)));
    mvc.perform(multipart(path + "/exchanges")
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(followUp)))
        .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Đã hết thời hạn gửi yêu cầu đổi trả hàng"));
    db.update("UPDATE order_exchange SET completed_at=? WHERE id=?", followUpCompletedAt, followUpId);

    mvc.perform(multipart(path + "/exchanges")
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(followUp)))
        .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isOk());
    long rejectedId = db.queryForObject("SELECT MAX(id) FROM order_exchange WHERE order_id=?", Long.class, order.id());
    String rejectedPath = "/api/admin/exchanges/" + rejectedId;
    int availableStock = db.queryForObject("SELECT stock FROM product WHERE id=5", Integer.class);
    if ("HCM".equals(zone)) {
      for (String status : List.of("APPROVED", "PICKED_UP", "INSPECTED")) {
        mvc.perform(patch(rejectedPath).cookie(staff).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(Map.of("status", status, "note", "Synthetic inspection"))))
            .andExpect(status().isNoContent());
      }
      assertThat(db.queryForObject("SELECT stock FROM product WHERE id=5", Integer.class)).isEqualTo(availableStock - 1);
    } else {
      mvc.perform(put(rejectedPath + "/pickup").cookie(staff).with(csrf()).contentType("application/json")
          .content(pickupAssignment)).andExpect(status().isBadRequest());
    }
    mvc.perform(patch(rejectedPath).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("status", "REJECTED", "note", " "))))
        .andExpect(status().isBadRequest());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(patch(rejectedPath).cookie(staff).with(csrf()).contentType("application/json").content(rejection))
          .andExpect(status().isNoContent());
    }
    mvc.perform(get(rejectedPath).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("REJECTED"))
        .andExpect(jsonPath("$.decisionNote").value("Synthetic inspection result"))
        .andExpect(jsonPath("$.returnShipperId").doesNotExist());
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].id").value(rejectedId))
        .andExpect(jsonPath("$.requests[0].status").value("REJECTED"))
        .andExpect(jsonPath("$.requests[0].decisionNote").value("Synthetic inspection result"))
        .andExpect(jsonPath("$.exchangeExpired").value(false))
        .andExpect(jsonPath("$.eligibleItems").isEmpty());
    mvc.perform(get(path + "/exchanges").cookie(outsider)).andExpect(status().isNotFound());
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=5", Integer.class)).isEqualTo(availableStock);
    mvc.perform(multipart(path + "/exchanges")
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(followUp)))
        .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].id").value(rejectedId));
    followUp.put("requestKey", UUID.randomUUID());
    mvc.perform(multipart(path + "/exchanges")
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(followUp)))
        .file(new MockMultipartFile("files", "example.mp4", "video/mp4", video))
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Đơn hàng này đã có yêu cầu đổi trả bị từ chối và không thể gửi yêu cầu mới"));
    assertThat(db.queryForObject("SELECT MAX(id) FROM order_exchange WHERE order_id=?", Long.class, order.id()))
        .isEqualTo(rejectedId);
  }

  @Test
  void stockReceiptsRequireOneSupplierAndRollBackInvalidProducts() throws Exception {
    String path = "/api/admin/stock-receipts";
    String sku = db.queryForObject("SELECT sku FROM product WHERE id=1", String.class);
    long supplierId = db.queryForObject("SELECT supplier_id FROM product WHERE id=1", Long.class);
    String supplierName = db.queryForObject("SELECT name FROM supplier WHERE id=?", String.class, supplierId);
    int otherStock = db.queryForObject("SELECT stock FROM product WHERE id=2", Integer.class);
    Cookie staff = admin();
    mvc.perform(get("/api/admin/suppliers").cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/suppliers").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
    mvc.perform(get("/api/admin/products/1").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.supplier.name").value(supplierName));
    mvc.perform(get("/api/products/1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.supplier").doesNotHaveJsonPath());
    String manual = mapper.writeValueAsString(Map.of("requestKey", UUID.randomUUID(), "supplierId", supplierId,
        "items", List.of(Map.of("productId", 1, "quantity", 2))));
    mvc.perform(post(path).cookie(customer).with(csrf()).contentType("application/json").content(manual))
        .andExpect(status().isForbidden());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(manual))
          .andExpect(status().isOk()).andExpect(jsonPath("$.summary.quantity").value(2))
          .andExpect(jsonPath("$.summary.supplierName").value(supplierName))
          .andExpect(jsonPath("$.items[0].sku").value(sku));
    }
    for (long invalidId : List.of(2L, Long.MAX_VALUE)) {
      String invalid = mapper.writeValueAsString(Map.of("requestKey", UUID.randomUUID(), "supplierId", supplierId,
          "items", List.of(Map.of("productId", 1, "quantity", 3), Map.of("productId", invalidId, "quantity", 1))));
      mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(invalid))
          .andExpect(status().isBadRequest());
    }
    var noSupplier = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(manual);
    noSupplier.remove("supplierId");
    mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(noSupplier.toString()))
        .andExpect(status().isBadRequest());
    noSupplier.put("requestKey", UUID.randomUUID().toString());
    noSupplier.put("supplierId", Long.MAX_VALUE);
    mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(noSupplier.toString()))
        .andExpect(status().isBadRequest());
    mvc.perform(post(path + "/csv").cookie(staff).with(csrf()).contentType("application/json").content("{}"))
        .andExpect(status().isMethodNotAllowed());
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(32);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=2", Integer.class)).isEqualTo(otherStock);
    mvc.perform(get(path).cookie(staff)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].supplierName").value(supplierName));
    long oldReceipt = db.queryForObject("""
        INSERT INTO stock_receipt(request_key,created_by,source,note)
        SELECT ?,id,'CSV','Synthetic legacy receipt' FROM app_user WHERE email='admin@test.local' RETURNING id
        """, Long.class, UUID.randomUUID());
    mvc.perform(get(path + "/" + oldReceipt).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.summary.source").value("CSV")).andExpect(jsonPath("$.summary.supplierName").doesNotExist());
  }

  @Test
  void adminModeratesReviewAndRevokesDisabledCustomerSessions() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP-INTERVAL '8 days' WHERE id=?", order.id());
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    mvc.perform(post("/api/orders/" + order.id() + "/reviews").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("productId", 1, "rating", 5, "content", "Synthetic review"))))
        .andExpect(status().isOk());
    Cookie staff = admin();
    mvc.perform(get("/api/admin/customers").param("q", "customer").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].orderCount").value(1));
    mvc.perform(get("/api/admin/reviews").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].visible").value(true));
    mvc.perform(get("/api/products/1")).andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewSummary.count").value(1))
        .andExpect(jsonPath("$.reviewSummary.average").value(5));
    mvc.perform(get("/api/products").param("cards", "true").param("size", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].reviewSummary.count").value(1));
    mvc.perform(patch("/api/admin/reviews/" + order.id() + "/1").cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("visible", false))))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/products/1/verified-reviews")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/products/1")).andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewSummary.count").value(0))
        .andExpect(jsonPath("$.reviewSummary.average").doesNotHaveJsonPath());
    mvc.perform(patch("/api/admin/customers/" + owner).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("enabled", false)))).andExpect(status().isNoContent());
    mvc.perform(get("/api/orders").cookie(customer)).andExpect(status().isUnauthorized());

    var date = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString();
    mvc.perform(get("/api/admin/reports").param("from", date).param("to", date).cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.orders[0].count").value(1))
        .andExpect(jsonPath("$.dailySales[0].amount").value(order.total()));
  }

  @Test
  @org.springframework.transaction.annotation.Transactional
  void adminGalleryOrderSurvivesLegacyUpdatesAndCanBeCleared() throws Exception {
    Cookie staff = admin();
    var payload = mapper.createObjectNode();
    payload.put("sku", "SYNTHETIC-GALLERY");
    payload.put("name", "Synthetic gallery");
    payload.put("categoryId", db.queryForObject("SELECT category_id FROM product WHERE id=1", Long.class));
    payload.put("description", "Synthetic description");
    payload.put("price", 200000);
    payload.put("supplierId", 2);
    payload.put("stock", 10);
    payload.put("skins", "Da thường");
    payload.put("ingredients", "Glycerin");
    payload.put("active", true);
    payload.put("imageUrl", "/images/cover.webp");
    payload.putArray("galleryImageUrls").add("/images/angle.webp").add("/images/detail.webp").add("/images/angle.webp");

    var response = mvc.perform(post("/api/admin/products").cookie(staff).with(csrf())
        .contentType("application/json").content(payload.toString()))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.galleryImageUrls.length()").value(2))
        .andExpect(jsonPath("$.supplier.id").value(2)).andExpect(jsonPath("$.stock").value(0)).andReturn();
    long id = mapper.readTree(response.getResponse().getContentAsString()).path("id").asLong();
    mvc.perform(get("/api/products/" + id)).andExpect(status().isOk())
        .andExpect(jsonPath("$.galleryImageUrls[0]").value("/images/angle.webp"))
        .andExpect(jsonPath("$.galleryImageUrls[1]").value("/images/detail.webp"));

    String path = "/api/admin/products/" + id;
    payload.remove("galleryImageUrls");
    payload.remove("supplierId");
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.galleryImageUrls.length()").value(2))
        .andExpect(jsonPath("$.supplier.id").value(2)).andExpect(jsonPath("$.stock").value(0));
    payload.putArray("galleryImageUrls").add("/images/../bad.webp");
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isBadRequest());
    payload.putArray("galleryImageUrls");
    payload.put("supplierId", 3);
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.galleryImageUrls.length()").value(0))
        .andExpect(jsonPath("$.supplier.id").value(3));
  }

  @Test
  void catalogOptionsRenameAssignmentsAndArchiveFromDropdowns() throws Exception {
    Cookie staff = admin();
    String path = "/api/admin/catalog-options/skin-types";
    String option = mapper.writeValueAsString(Map.of("name", "Synthetic skin"));
    var result = mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(option))
        .andExpect(status().isCreated()).andReturn();
    long id = mapper.readTree(result.getResponse().getContentAsString()).path("id").asLong();
    var original = db.queryForObject("SELECT skins FROM product WHERE id=1", String.class);
    try {
      db.update("UPDATE product SET skins=? WHERE id=1", "Da khô,Synthetic skin");
      mvc.perform(put(path + "/" + id).cookie(staff).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("name", "Renamed skin", "active", true))))
          .andExpect(status().isOk());
      assertThat(db.queryForObject("SELECT skins FROM product WHERE id=1", String.class)).isEqualTo("Da khô,Renamed skin");
      mvc.perform(get("/api/products").param("skin", "Renamed skin"))
          .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1));
      mvc.perform(delete(path + "/" + id).cookie(staff).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(get("/api/skin-types")).andExpect(status().isOk())
          .andExpect(jsonPath("$[?(@.id==" + id + ")]").isEmpty());
    } finally {
      db.update("UPDATE product SET skins=? WHERE id=1", original);
      db.update("DELETE FROM skin_type WHERE id=?", id);
    }
  }

  String payload(String key, int qty) throws Exception {
    return mapper.writeValueAsString(
        Map.of(
            "requestKey",
            key,
            "recipient",
            "Nguyên",
            "phone",
            "0901234567",
            "address",
            "123 Đường thử nghiệm, TP HCM",
            "items",
            List.of(Map.of("productId", 1, "quantity", qty))));
  }

  @Test
  void catalogueFiltersBySkinAlongsideSearchAndCategory() throws Exception {
    mvc.perform(get("/api/products").param("q", "Dew Drops").param("categoryId", "2")
            .param("skin", "Da khô").param("cards", "true").param("size", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].sku").value("MOC-SE-001"));
    mvc.perform(get("/api/products").param("q", "Dew Drops").param("skin", "Da dầu"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
    mvc.perform(get("/api/products").param("skin", "Unknown"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void publicCatalogueAndValidation() throws Exception {
    mvc.perform(get("/api/products"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(6));
    mvc.perform(get("/api/products?size=10000")).andExpect(status().isBadRequest());
    mvc.perform(get("/api/categories")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").isNumber());
    mvc.perform(get("/api/products/availability").param("ids", "1,2,9999"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    mvc.perform(get("/api/products").param("q", "%"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
  }

  @Test
  void quoteChecksCurrentTotalWithoutMutatingStock() throws Exception {
    var request = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(payload(UUID.randomUUID().toString(), 2));
    request.put("deliveryZone", "HCM");
    request.put("paymentMethod", "COD");
    var quote = mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf())
            .contentType("application/json").content(request.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.minDays").value(1))
        .andExpect(jsonPath("$.maxDays").value(2)).andReturn();
    long expected = mapper.readTree(quote.getResponse().getContentAsString()).path("total").asLong();
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
    request.put("expectedTotal", expected);
    db.update("UPDATE product SET list_price=list_price+100 WHERE id=1");
    try {
      mvc.perform(post("/api/orders").cookie(customer).with(csrf())
          .contentType("application/json").content(request.toString())).andExpect(status().isConflict());
      assertThat(db.queryForObject("SELECT COUNT(*) FROM shop_order", Integer.class)).isZero();
    } finally {
      db.update("UPDATE product SET list_price=list_price-100 WHERE id=1");
    }
  }

  @Test
  void guestCheckoutIsIdempotentAndCanBeAddedToAccountHistory() throws Exception {
    String body = payload(UUID.randomUUID().toString(), 2);
    String token = UUID.randomUUID().toString();
    mvc.perform(post("/api/orders/quote").with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isOk());
    mvc.perform(post("/api/guest/orders").header("X-Guest-Checkout", token)
        .contentType("application/json").content(body)).andExpect(status().isForbidden());
    var placement = mvc.perform(post("/api/guest/orders").with(csrf()).header("X-Guest-Checkout", token)
        .contentType("application/json").content(body)).andExpect(status().isCreated()).andReturn();
    long id = mapper.readTree(placement.getResponse().getContentAsString()).path("id").asLong();
    String path = "/api/guest/orders/" + id;
    Cookie receipt = placement.getResponse().getCookie("MOC_GUEST_" + id);
    assertThat(receipt.isHttpOnly()).isTrue();
    assertThat(receipt.getPath()).isEqualTo("/api/guest/orders");

    mvc.perform(post("/api/guest/orders").with(csrf()).header("X-Guest-Checkout", token)
        .contentType("application/json").content(body))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(28);
    mvc.perform(get(path).cookie(receipt)).andExpect(status().isOk()).andExpect(jsonPath("$.payment.method").value("COD"));
    mvc.perform(get("/api/guest/orders").cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].items[0].quantity").value(2));
    mvc.perform(get("/api/guest/orders").param("orderId", Long.toString(id))
        .param("from", "2000-01-01").param("minTotal", "1").cookie(receipt))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
    mvc.perform(get("/api/guest/orders").param("orderId", Long.toString(id)).param("maxTotal", "0").cookie(receipt))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/guest/orders").param("before", Long.toString(id)).cookie(receipt))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/guest/orders")).andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/guest/orders").cookie(new Cookie(receipt.getName(), UUID.randomUUID().toString())))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/guest/orders").cookie(new Cookie("MOC_GUEST_" + (id + 1), token)))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get(path)).andExpect(status().isNotFound());
    mvc.perform(get("/api/orders/" + id).cookie(customer)).andExpect(status().isNotFound());
    mvc.perform(get("/api/orders").cookie(customer)).andExpect(content().json("[]"));
    mvc.perform(get("/api/orders/" + id + "/delivery").cookie(customer)).andExpect(status().isNotFound());
    mvc.perform(get("/api/admin/orders/" + id).cookie(admin())).andExpect(status().isOk());
    mvc.perform(post(path + "/claim").cookie(receipt).with(csrf())).andExpect(status().isUnauthorized());
    mvc.perform(post(path + "/claim").cookie(customer).with(csrf())).andExpect(status().isNotFound());
    var legacyReceipt = new Cookie(receipt.getName(), receipt.getValue());
    legacyReceipt.setPath(path);
    mvc.perform(get(path).cookie(legacyReceipt)).andExpect(status().isOk());
    var claimed = mvc.perform(post(path + "/claim").cookie(legacyReceipt, customer).with(csrf()))
        .andExpect(status().isNoContent()).andReturn();
    assertThat(claimed.getResponse().getHeaders("Set-Cookie"))
        .anyMatch(value -> value.contains("Path=" + path + ";") && value.contains("Max-Age=0"))
        .anyMatch(value -> value.contains("Path=/api/guest/orders;") && value.contains("Max-Age=0"));
    mvc.perform(get("/api/orders").cookie(customer)).andExpect(jsonPath("$[0].id").value(id));
    mvc.perform(get("/api/orders").param("orderId", Long.toString(id)).cookie(customer))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id));
    mvc.perform(get("/api/orders").param("to", "2000-01-01").cookie(customer))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/guest/orders").cookie(receipt)).andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get(path).cookie(receipt)).andExpect(status().isNotFound());
    mvc.perform(post("/api/guest/orders").with(csrf()).header("X-Guest-Checkout", token)
        .contentType("application/json").content(body)).andExpect(status().isNotFound());
  }

  @Test
  void priceSortedPagesKeepOrdersWithEqualTotals() throws Exception {
    var placed = new ArrayList<JsonNode>();
    for (int quantity : List.of(2, 1, 2)) {
      var response = mvc.perform(post("/api/orders").cookie(customer).with(csrf())
          .contentType("application/json").content(payload(UUID.randomUUID().toString(), quantity)))
          .andExpect(status().isCreated()).andReturn().getResponse();
      placed.add(mapper.readTree(response.getContentAsString()));
    }
    var earlier = placed.get(0);
    var cheaper = placed.get(1);
    var later = placed.get(2);
    mvc.perform(get("/api/orders").cookie(customer).param("sort", "PRICE_ASC"))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(cheaper.path("id").asLong()));
    mvc.perform(get("/api/orders").cookie(customer).param("sort", "PRICE_DESC").param("limit", "1"))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(later.path("id").asLong()));
    mvc.perform(get("/api/orders").cookie(customer).param("sort", "PRICE_DESC").param("limit", "1")
        .param("before", later.path("id").asText()).param("beforeTotal", later.path("total").asText()))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(earlier.path("id").asLong()));
  }

  @Test
  void guestCanOpenSepayAndCancelAnUnpaidOrder() throws Exception {
    var body = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(payload(UUID.randomUUID().toString(), 1));
    body.put("paymentMethod", "SEPAY");
    var placement = mvc.perform(post("/api/guest/orders").with(csrf())
        .header("X-Guest-Checkout", UUID.randomUUID().toString())
        .contentType("application/json").content(body.toString())).andExpect(status().isCreated()).andReturn();
    long id = mapper.readTree(placement.getResponse().getContentAsString()).path("id").asLong();
    String path = "/api/guest/orders/" + id;
    Cookie receipt = placement.getResponse().getCookie("MOC_GUEST_" + id);
    mvc.perform(get(path + "/sepay-va").cookie(receipt)).andExpect(jsonPath("$.available").value(false));
    var checkout = mvc.perform(post(path + "/sepay").cookie(receipt).with(csrf())).andExpect(status().isOk()).andReturn();
    String invoice = mapper.readTree(checkout.getResponse().getContentAsString()).path("invoice").asText();
    mvc.perform(get(path + "/sepay/" + invoice)).andExpect(status().isNotFound());
    mvc.perform(get(path + "/sepay/" + invoice).cookie(receipt))
        .andExpect(status().isOk()).andExpect(jsonPath("$.order.id").value(id));
    mvc.perform(post(path + "/cancel").with(csrf())).andExpect(status().isNotFound());
    mvc.perform(post(path + "/cancel").cookie(receipt).with(csrf()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
  }

  @Test
  void savedCheckoutShippingBelongsToTheSignedInCustomer() throws Exception {
    String path = "/api/checkout/shipping";
    String body = """
        {"recipient":"Test Recipient","phone":"0900000000","address":"Synthetic Delivery Address","deliveryZone":"HCM"}
        """;
    mvc.perform(put(path).with(csrf()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
    mvc.perform(get(path).cookie(customer)).andExpect(status().isNoContent());
    mvc.perform(put(path).cookie(customer).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isNoContent());
    mvc.perform(get(path).cookie(customer)).andExpect(status().isOk()).andExpect(content().json(body));
    mvc.perform(get(path).cookie(register("shipping-outsider@test.local"))).andExpect(status().isNoContent());
  }

  @Test
  void expiryRestoresStockAndVoucherOnceAndLatePaymentNeedsReview() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var line = List.of(new OrderInput.Line(1, 1));
    var source = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567", "Test delivery address", "COD", line));
    db.update("INSERT INTO moc_late_voucher(source_order_id,user_id) VALUES (?,?)", source.id(), owner);
    var online = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567", "Test delivery address", "SEPAY", line, "OTHER", source.id(), null));
    assertThat(online.paymentExpiresAt()).isNotNull();
    var checkout = mvc.perform(post("/api/orders/" + online.id() + "/sepay").cookie(customer).with(csrf()))
        .andExpect(status().isOk()).andReturn();
    String invoice = mapper.readTree(checkout.getResponse().getContentAsString()).path("invoice").asText();
    db.update("UPDATE shop_order SET payment_expires_at=CURRENT_TIMESTAMP-INTERVAL '2 hours' WHERE id=?", online.id());
    cancellations.expire(online.id());
    cancellations.expire(online.id());
    mvc.perform(get("/api/orders/" + online.id()).cookie(customer)).andExpect(jsonPath("$.status").value("CANCELLED"));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
    assertThat(db.queryForObject("SELECT redeemed_order_id FROM moc_late_voucher WHERE source_order_id=?", Long.class, source.id())).isNull();

    String event = mapper.writeValueAsString(Map.of("notification_type", "ORDER_PAID",
        "order", Map.of("order_invoice_number", invoice, "order_status", "CAPTURED", "order_currency", "VND", "order_amount", online.total()),
        "transaction", Map.of("id", "test-receipt", "transaction_id", "test-gateway", "transaction_status", "APPROVED",
            "transaction_type", "PAYMENT", "payment_method", "BANK_TRANSFER", "transaction_currency", "VND", "transaction_amount", online.total())));
    mvc.perform(post("/api/payments/sepay/ipn").contentType("application/json").content(event)).andExpect(status().isUnauthorized());
    for (int retry = 0; retry < 2; retry++) {
      mvc.perform(post("/api/payments/sepay/ipn").header("X-Secret-Key", "local-test-ipn-secret")
          .contentType("application/json").content(event)).andExpect(status().isOk());
    }
    assertThat(db.queryForObject("SELECT COUNT(*) FROM sepay_receipt", Integer.class)).isEqualTo(1);
    Cookie staff = admin();
    mvc.perform(get("/api/admin/orders?issues=true").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(online.id()))
        .andExpect(jsonPath("$[0].status").value("CANCELLED"))
        .andExpect(jsonPath("$[0].payment.status").value("PAID"))
        .andExpect(jsonPath("$[0].refundRequired").doesNotExist());
    mvc.perform(get("/api/admin/orders/" + online.id() + "/sepay-refunds").cookie(staff))
        .andExpect(status().isNotFound());
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
  }

  @Test
  void loginThrottlesRepeatedFailures() throws Exception {
    for (int attempt = 0; attempt <= 10; attempt++) {
      mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
          .content("{\"email\":\"customer@test.local\",\"password\":\"wrong\"}"))
          .andExpect(status().is(attempt < 10 ? 401 : 429));
    }
  }

  @Test
  void authenticationAndAuthorization() throws Exception {
    mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/admin/products").cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/products").cookie(admin())).andExpect(status().isOk());
    mvc.perform(get("/api/auth/me").cookie(customer))
        .andExpect(jsonPath("$.email").value("customer@test.local"));
  }

  @Test
  void rejectsMissingCsrfAndInvalidPassword() throws Exception {
    mvc.perform(post("/api/auth/login").contentType("application/json").content("{}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/auth/login")
                .with(csrf())
                .contentType("application/json")
                .content("{\"email\":\"customer@test.local\",\"password\":\"wrong\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void cookieCsrfEndpointWorks() throws Exception {
    var r = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
    String token = mapper.readTree(r.getResponse().getContentAsString()).get("token").asText();
    mvc.perform(
            post("/api/auth/login")
                .cookie(new Cookie("XSRF-TOKEN", token))
                .header("X-XSRF-TOKEN", token)
                .contentType("application/json")
                .content("{\"email\":\"customer@test.local\",\"password\":\"Customer123!\"}"))
        .andExpect(status().isOk());
  }

  @Test
  void priceComesFromDatabaseAndDuplicateRequestDoesNotConsumeAgain() throws Exception {
    String p = payload(UUID.randomUUID().toString(), 2);
    var first =
        mvc.perform(
                post("/api/orders")
                    .cookie(customer)
                    .with(csrf())
                    .contentType("application/json")
                    .content(p))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.total").value(490000))
            .andReturn();
    var second =
        mvc.perform(
                post("/api/orders")
                    .cookie(customer)
                    .with(csrf())
                    .contentType("application/json")
                    .content(p))
            .andExpect(status().isCreated())
            .andReturn();
    assertThat(mapper.readTree(first.getResponse().getContentAsString()).get("id"))
        .isEqualTo(mapper.readTree(second.getResponse().getContentAsString()).get("id"));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class))
        .isEqualTo(28);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void deliveryFailuresRescheduleReassignAndCancelForAccountOrGuest(boolean guest) throws Exception {
    var shipper = register("assigned-shipper@test.local");
    var other = register("other-shipper@test.local");
    var admin = admin();
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email IN (?,?)",
        "assigned-shipper@test.local", "other-shipper@test.local");
    long shipperId = db.queryForObject("SELECT id FROM app_user WHERE email=?", Long.class, "assigned-shipper@test.local");
    var checkout = guest
        ? post("/api/guest/orders").header("X-Guest-Checkout", UUID.randomUUID().toString())
        : post("/api/orders").cookie(customer);
    var placed = mvc.perform(checkout.with(csrf())
        .contentType("application/json").content(payload(UUID.randomUUID().toString(), 2)))
        .andExpect(status().isCreated()).andReturn();
    long id = mapper.readTree(placed.getResponse().getContentAsString()).path("id").asLong();
    String labelPath = "/api/admin/orders/" + id + "/shipping-label";
    mvc.perform(get(labelPath).cookie(admin)).andExpect(status().isBadRequest());
    mvc.perform(get(labelPath).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(patch("/api/admin/orders/" + id).cookie(admin).with(csrf())
        .contentType("application/json").content("{\"status\":\"CONFIRMED\"}"))
        .andExpect(status().isOk());
    var label = mvc.perform(get(labelPath).cookie(admin)).andExpect(status().isOk())
        .andExpect(content().contentType("application/pdf"))
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"MV-GH-" + id + ".pdf\""))
        .andReturn().getResponse().getContentAsByteArray();
    try (var document = Loader.loadPDF(label)) {
      assertThat(new PDFTextStripper().getText(document))
          .contains("Mộc Shipping", "GIAO HÀNG", "MV-GH-" + id, "Mã đơn hàng: #" + id,
              "Mã QR", "Ngày đặt hàng:", "490.000 ₫", "5 kg", "2 × Sữa rửa mặt Daily Balance",
              "Chuyển hoàn sau 3 lần phát.", "Lưu kho tối đa 5 ngày.", "CHỮ KÝ NGƯỜI NHẬN")
          .containsPattern("(?s)NGƯỜI NHẬN.*Nguyên.*123 Đường thử nghiệm, TP HCM.*NGƯỜI GỬI.*Kho Mộc");
    }
    mvc.perform(put("/api/admin/orders/" + id + "/delivery").cookie(admin).with(csrf())
        .contentType("application/json").content("{\"shipperId\":" + shipperId + "}"))
        .andExpect(status().isOk());
    mvc.perform(get(labelPath).cookie(admin)).andExpect(status().isOk());
    mvc.perform(get("/api/shipper/deliveries").cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].items[0].quantity").value(2))
        .andExpect(jsonPath("$[0].items[0].sku").value("MOC-CL-001"))
        .andExpect(jsonPath("$[0].promisedDate").isString());
    mvc.perform(get("/api/shipper/deliveries").cookie(other)).andExpect(status().isOk())
        .andExpect(content().json("[]"));

    String task = "/api/shipper/deliveries/" + id;
    String assignment = "/api/admin/orders/" + id + "/delivery";
    String orderPath = (guest ? "/api/guest/orders/" : "/api/orders/") + id;
    Cookie receipt = guest ? placed.getResponse().getCookie("MOC_GUEST_" + id) : customer;
    long otherId = db.queryForObject("SELECT id FROM app_user WHERE email='other-shipper@test.local'", Long.class);
    LocalDate tomorrow = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1);
    String reschedule = mapper.writeValueAsString(Map.of("kind", "CUSTOMER_RESCHEDULED", "redeliveryDate", tomorrow.toString()));
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isOk());
    mvc.perform(post(task + "/failed").cookie(shipper).with(csrf()).contentType("application/json")
        .content(reschedule)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ASSIGNED"))
        .andExpect(jsonPath("$.redeliveryDate").value(tomorrow.toString()));
    mvc.perform(get(orderPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.redeliveryDate").value(tomorrow.toString()));
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isBadRequest());
    db.update("UPDATE order_delivery SET redelivery_date=? WHERE order_id=?", tomorrow.minusDays(1), id);
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isOk());
    mvc.perform(post(task + "/failed").cookie(shipper).with(csrf()).contentType("application/json")
        .content("{\"kind\":\"SHIPPER_ACCIDENT\"}")).andExpect(status().isOk())
        .andExpect(jsonPath("$.failureKind").value("SHIPPER_ACCIDENT"));
    mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", shipperId)))).andExpect(status().isBadRequest());
    mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", otherId)))).andExpect(status().isOk());
    mvc.perform(get(orderPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.deliveryReassigned").value(true));
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(post(task + "/start").cookie(other).with(csrf())).andExpect(status().isOk());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(task + "/failed").cookie(other).with(csrf()).contentType("application/json")
          .content("{\"kind\":\"CUSTOMER_UNREACHABLE\"}")).andExpect(status().isOk())
          .andExpect(jsonPath("$.orderStatus").value("CANCELLED"));
    }
    mvc.perform(get(orderPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.cancellationReason").value("CUSTOMER_UNREACHABLE"))
        .andExpect(jsonPath("$.refundStatus").doesNotExist());
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
    assertThat(db.queryForObject("SELECT COUNT(*) FROM order_delivery_event WHERE order_id=? AND action='CUSTOMER_UNREACHABLE'",
        Integer.class, id)).isEqualTo(1);
  }

  @Test
  void orderReadsIncludeCatalogImagesWithoutReplacingPurchasedDetails() throws Exception {
    var placed = mvc.perform(post("/api/orders").cookie(customer).with(csrf())
        .contentType("application/json").content(payload(UUID.randomUUID().toString(), 1)))
        .andExpect(status().isCreated()).andReturn();
    long id = mapper.readTree(placed.getResponse().getContentAsString()).path("id").asLong();
    var original = db.queryForMap("SELECT name,list_price,image_url,active FROM product WHERE id=1");
    String image = "/images/products/MOC-CL-001.webp";
    try {
      db.update("UPDATE product SET name='Renamed',list_price=1,image_url=?,active=FALSE WHERE id=1", image);
      mvc.perform(get("/api/orders/" + id).cookie(customer)).andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].imageUrl").value(image))
          .andExpect(jsonPath("$.items[0].sku").value("MOC-CL-001"))
          .andExpect(jsonPath("$.items[0].productName").value(original.get("name")))
          .andExpect(jsonPath("$.items[0].unitPrice").value(245000));
      mvc.perform(get("/api/orders").cookie(customer)).andExpect(status().isOk())
          .andExpect(jsonPath("$[0].items[0].imageUrl").value(image));
      mvc.perform(get("/api/admin/orders/" + id).cookie(admin())).andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].imageUrl").value(image));
    } finally {
      db.update("UPDATE product SET name=?,list_price=?,image_url=?,active=? WHERE id=1",
          original.get("name"), original.get("list_price"), original.get("image_url"), original.get("active"));
    }
  }

  @Test
  void insufficientStockRollsBackEntireOrder() throws Exception {
    db.update("UPDATE product SET stock=0 WHERE id=2");
    String p =
        mapper.writeValueAsString(
            Map.of(
                "requestKey",
                UUID.randomUUID(),
                "recipient",
                "Nguyên",
                "phone",
                "0901234567",
                "address",
                "123 Đường thử nghiệm",
                "items",
                List.of(
                    Map.of("productId", 1, "quantity", 1), Map.of("productId", 2, "quantity", 1))));
    mvc.perform(
            post("/api/orders")
                .cookie(customer)
                .with(csrf())
                .contentType("application/json")
                .content(p))
        .andExpect(status().isBadRequest());
    assertThat(db.queryForObject("SELECT count(*) FROM shop_order", Integer.class)).isZero();
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class))
        .isEqualTo(30);
  }

  @Test
  void customersCannotReadOthersOrdersAndStatusMustAdvance() throws Exception {
    var r =
        mvc.perform(
                post("/api/orders")
                    .cookie(customer)
                    .with(csrf())
                    .contentType("application/json")
                    .content(payload(UUID.randomUUID().toString(), 1)))
            .andReturn();
    long id = mapper.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    mvc.perform(get("/api/orders/" + id).cookie(register("other@test.local")))
        .andExpect(status().isNotFound());
    Cookie a = admin();
    mvc.perform(
            patch("/api/admin/orders/" + id)
                .cookie(a)
                .with(csrf())
                .contentType("application/json")
                .content("{\"status\":\"DELIVERED\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            patch("/api/admin/orders/" + id)
                .cookie(a)
                .with(csrf())
                .contentType("application/json")
                .content("{\"status\":\"CONFIRMED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED"));
  }

  @Test
  void recommendationsEnforceExclusionsAndBudget() throws Exception {
    mvc.perform(
            put("/api/profile")
                .cookie(customer)
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"skin\":\"Da dầu\",\"budget\":300000,\"needs\":\"Dưỡng"
                        + " ẩm\",\"avoid\":\"Glycerin\"}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/recommendations").cookie(customer))
        .andExpect(status().isOk())
        .andExpect(content().json("[]"));
  }

  @Test
  void logoutRevokesSession() throws Exception {
    mvc.perform(post("/api/auth/logout").cookie(customer).with(csrf()))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/auth/me").cookie(customer)).andExpect(status().isUnauthorized());
  }

  @Test
  void concurrentOrdersCannotOversell() throws Exception {
    Cookie other = register("parallel@test.local");
    var users =
        db.queryForList("SELECT id FROM app_user WHERE role='CUSTOMER' ORDER BY id", Long.class);
    db.update("UPDATE product SET stock=1 WHERE id=1");
    var latch = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Boolean>> jobs = new ArrayList<>();
      for (long user : users)
        jobs.add(
            pool.submit(
                () -> {
                  latch.await();
                  try {
                    orders.place(
                        user,
                        new OrderInput(
                            UUID.randomUUID(),
                            "Test",
                            "0901234567",
                            "123 Address Test",
                            "COD", List.of(new OrderInput.Line(1, 1))));
                    return true;
                  } catch (vn.moc.common.ApiException e) {
                    return false;
                  }
                }));
      latch.countDown();
      int success = 0;
      for (var job : jobs) if (job.get(15, TimeUnit.SECONDS)) success++;
      assertThat(success).isEqualTo(1);
      assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isZero();
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void authenticatedReadDoesNotInvalidateCsrfForNextWrite() throws Exception {
    var response = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
    String token =
        mapper.readTree(response.getResponse().getContentAsString()).get("token").asText();
    Cookie xsrf = new Cookie("XSRF-TOKEN", token);
    var read =
        mvc.perform(get("/api/auth/me").cookie(customer, xsrf))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(read.getResponse().getHeaders("Set-Cookie"))
        .noneMatch(h -> h.startsWith("XSRF-TOKEN=;") || h.contains("Max-Age=0"));
    mvc.perform(
            put("/api/profile")
                .cookie(customer, xsrf)
                .header("X-XSRF-TOKEN", token)
                .contentType("application/json")
                .content(
                    "{\"skin\":\"Da dầu\",\"budget\":300000,\"needs\":\"Dưỡng"
                        + " ẩm\",\"avoid\":\"\"}"))
        .andExpect(status().isOk());
  }
}
