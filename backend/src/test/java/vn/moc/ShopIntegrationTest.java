package vn.moc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.order.*;
import vn.moc.aftersale.ReviewModeration;

@SpringBootTest(properties = {
    "spring.mail.host=localhost",
    "moc.password-reset.origin=https://moc.test",
    "moc.password-reset.from=no-reply@moc.test",
    "moc.review-moderation.initial-delay-ms=86400000",
    "moc.skin-photo.relay-key=synthetic-relay-key-0123456789abcdef",
    "moc.skin-photo.service-url="
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
class ShopIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcTemplate db;
  @Autowired vn.moc.catalog.ProductRepository imageProducts;

  private vn.moc.catalog.ProductInput imageInput(String image) {
    return new vn.moc.catalog.ProductInput("SYNTHETIC-IMAGE","Name",1,"Description",1000L,1,"Da thường","Glycerin","green",true,
        image,"plain",null,null,null,null,null,null,null);
  }

  @Test @Transactional
  void createRequiresImage() {
    assertThatThrownBy(() -> imageProducts.create(imageInput(null))).isInstanceOf(vn.moc.common.ApiException.class);
  }

  @Test @Transactional
  void rejectsUnsafeImageUrl() {
    assertThatThrownBy(() -> imageProducts.create(imageInput("javascript:alert(1)"))).isInstanceOf(vn.moc.common.ApiException.class);
  }

  @Test @Transactional
  void updatePreservesOldImageAndCanReplaceIt() {
    var p = imageProducts.create(imageInput("/images/old.webp"));
    assertThat(imageProducts.update(p.id(),imageInput(null)).imageUrl()).isEqualTo("/images/old.webp");
    assertThat(imageProducts.update(p.id(),imageInput("/images/new.webp")).imageUrl()).isEqualTo("/images/new.webp");
    assertThat(imageProducts.all(true)).anyMatch(row -> row.id()==p.id() && "/images/new.webp".equals(row.imageUrl()));
  }

  @Autowired OrderService orders;
  @Autowired OrderCancellationService cancellations;
  @Autowired vn.moc.aftersale.ExchangeService exchanges;
  @Autowired vn.moc.delivery.DeliveryService deliveries;
  @Autowired vn.moc.delivery.CodLimits codLimits;
  @Autowired vn.moc.delivery.ParcelController parcels;
  @Autowired vn.moc.delivery.ShipperPayrollService payroll;
  @MockitoBean ReviewModeration moderation;
  @Autowired vn.moc.aftersale.ReviewModerationWorker reviewWorker;
  @MockitoBean org.springframework.mail.javamail.JavaMailSender mail;
  Cookie customer;

  private void postOperation(Cookie actor,String path,Object data,int expected) throws Exception {
    mvc.perform(post("/api/admin/"+path).cookie(actor).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(data))).andExpect(status().is(expected));
  }

  @Test @Transactional
  void expiryQuotaAndWages() throws Exception {
    var staff=admin();
    var today=vn.moc.admin.Inventory.today();
    var month=java.time.YearMonth.from(today).toString();
    var expired=Map.of("productId",1,"code","OLD","made",today.minusYears(2).toString(),"expiry",today.minusDays(1).toString());
    postOperation(staff,"inventory/lots",Map.of("requestKey",UUID.randomUUID(),"quantity",29,"lot",expired),204);
    var quote=Map.of("items",List.of(Map.of("productId",1,"quantity",2)),"paymentMethod","COD");
    mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(quote))).andExpect(status().isBadRequest());
    postOperation(staff,"promotions",Map.of("name","Sample","code","SAVE","starts",today.toString(),
        "ends",today.toString(),"percent",false,"value",1000,"quota",1),204);
    mvc.perform(get("/api/admin/promotions").cookie(staff)).andExpect(jsonPath("$[0].starts").value(today.toString()));
    long owner=db.queryForObject("SELECT id FROM app_user WHERE role='CUSTOMER'",Long.class);
    var order=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000","Test address","COD",
        List.of(new OrderInput.Line(1,1)), "HCM",null,null,"SAVE"));
    var other=Map.of("items",List.of(Map.of("productId",2,"quantity",1)),"paymentMethod","COD","promoCode","SAVE");
    mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(other))).andExpect(status().isBadRequest());
    cancellations.cancel(order.id(),owner);
    mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(other))).andExpect(status().isOk()).andExpect(jsonPath("$.discount").value(1000));
    db.update("UPDATE app_user SET role='EMPLOYEE' WHERE id=?",owner);
    mvc.perform(put("/api/admin/shipper-payroll/"+owner).param("month",month).cookie(staff).with(csrf())
        .contentType("application/json").content("""
            {"basePay":100000,"perDeliveryPay":0,"revision":0,"terms":{"mode":"FIXED","allowance":5000}}
            """)).andExpect(status().isOk()).andExpect(jsonPath("$.totalPay").value(105000));
    mvc.perform(get("/api/admin/finance").param("month",month).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.unpaidWages").value(105000)).andExpect(jsonPath("$.net").value(-105000));
  }

  @Test @Transactional
  void operationsRoundTrip() throws Exception {
    var staff=admin();
    var today=vn.moc.admin.Inventory.today();
    var month=java.time.YearMonth.from(today).toString();
    var supplier=db.queryForObject("SELECT supplier_id FROM product WHERE id=1",Long.class);
    var lines=List.of(Map.of("productId",1,"quantity",5,"unitCost",10000));
    var purchase=Map.of("requestKey",UUID.randomUUID(),"supplierId",supplier,"dueDate",today.toString(),"lines",lines);
    postOperation(customer,"purchases",purchase,403);
    postOperation(staff,"partners",Map.of("name","Test   Vendor","phone"," 1900 1234 "),204);
    postOperation(staff,"partners",Map.of("name"," test vendor ","phone","0900000000"),400);
    postOperation(staff,"partners",Map.of("name","Second","phone"," ","email","","contact","Note only"),400);
    for(String phone:List.of("1234567","call me now","1234567890123456"))
      postOperation(staff,"partners",Map.of("name","Second","phone",phone),400);
    for(String email:List.of("not-an-email","vendor@localhost"))
      postOperation(staff,"partners",Map.of("name","Second","email",email),400);
    postOperation(staff,"partners",Map.of("name","Second","email","vendor@example.test"),204);
    long vendor=db.queryForObject("SELECT id FROM supplier WHERE name='Second'",Long.class);
    mvc.perform(put("/api/admin/partners/"+vendor).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("name","Second","phone","+84 (28) 3823-4567","email","vendor@example.test",
            "address","Synthetic address","contact","Office hours")))).andExpect(status().isNoContent());
    mvc.perform(get("/api/admin/purchases").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.partners[?(@.name=='Test Vendor')].phone").value("1900 1234"))
        .andExpect(jsonPath("$.partners[?(@.id=="+vendor+")].phone").value("+84 (28) 3823-4567"))
        .andExpect(jsonPath("$.partners[?(@.id=="+vendor+")].address").value("Synthetic address"))
        .andExpect(jsonPath("$.partners[?(@.id=="+vendor+")].contact").value("Office hours"));
    postOperation(staff,"purchases",Map.of("requestKey",UUID.randomUUID(),"supplierId",supplier,
        "dueDate",today.minusDays(1).toString(),"lines",lines),400);
    postOperation(staff,"purchases",purchase,204);
    postOperation(staff,"purchases",purchase,204);
    long id=db.queryForObject("SELECT id FROM purchase_order",Long.class);
    mvc.perform(get("/api/admin/purchases").cookie(staff)).andExpect(jsonPath("$.orders[0].supplierId").value(supplier));
    String path="purchases/"+id;
    postOperation(staff,"purchases",Map.of("requestKey",purchase.get("requestKey"),"supplierId",supplier,
        "dueDate",today.toString(),"lines",List.of(Map.of("productId",1,"quantity",6,"unitCost",10000))),400);
    postOperation(staff,path+"/pay",Map.of("amount",1,"reference","EARLY"),400);
    var lots=List.of(Map.of("productId",1,"code","L1","made",today.toString(),"expiry",today.plusDays(30).toString()));
    postOperation(staff,path+"/receive",Map.of("lots",lots),204);
    postOperation(staff,path+"/receive",Map.of("lots",lots),400);
    postOperation(staff,path+"/pay",Map.of("amount",30000,"reference","TEST-1"),204);
    postOperation(staff,path+"/pay",Map.of("amount",30000,"reference","TEST-2"),400);
    postOperation(staff,path+"/pay",Map.of("amount",1,"reference"," test-1 "),400);
    postOperation(staff,path+"/cancel",Map.of(),400);
    long lot=db.queryForObject("SELECT id FROM stock_lot WHERE receipt_id IS NOT NULL",Long.class);
    var check=Map.of("productId",1,"lotId",lot,"expected",5,"actual",4,"note","Test","nextDate",today.plusMonths(1).toString());
    postOperation(staff,"inventory/checks",check,204);
    postOperation(staff,"inventory/checks",check,400);
    mvc.perform(get("/api/admin/inventory").cookie(staff)).andExpect(status().isOk());
    mvc.perform(get("/api/admin/purchases").cookie(staff)).andExpect(status().isOk());
    postOperation(staff,"promotions",Map.of("name","Test","code","TEST99","starts",today.toString(),
        "ends",today.plusDays(2).toString(),"percent",true,"value",10,"minimum",0,"ceiling",5000,"quota",1),204);
    mvc.perform(get("/api/admin/promotions").cookie(staff)).andExpect(status().isOk());
    long owner=db.queryForObject("SELECT id FROM app_user WHERE role='CUSTOMER'",Long.class);
    var order=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000","Test address","COD",
        List.of(new OrderInput.Line(1,3)), "HCM",null,null,"test99"));
    assertThat(order.total()).isEqualTo(order.items().get(0).unitPrice()*3-5000);
    assertThat(db.queryForObject("SELECT line_cost FROM order_item WHERE order_id=?",Long.class,order.id())).isEqualTo(30000);
    orders.advance(order.id(),"CONFIRMED");
    orders.advance(order.id(),"SHIPPING");
    long admin=db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1",Long.class);
    cancellations.cancelByAdmin(order.id(),admin,"Test");
    var received=Map.of("note","Test","resellable",false,"items",List.of(Map.of("productId",1,"good",2)));
    postOperation(staff,"orders/"+order.id()+"/stock-return",received,200);
    postOperation(staff,"orders/"+order.id()+"/stock-return",received,200);
    assertThat(db.queryForObject("SELECT quantity FROM stock_lot WHERE id=?",Integer.class,lot)).isEqualTo(3);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1",Integer.class)).isEqualTo(33);
    postOperation(staff,"finance/expenses",Map.of("requestKey",UUID.randomUUID(),"incurred",today.toString(),
        "category","Test","amount",1000,"note","Test"),204);
    mvc.perform(get("/api/admin/finance").param("month",month).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.payable").value(20000)).andExpect(jsonPath("$.net").value(-1000));
  }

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

  @Test @Transactional
  void staffActivity() throws Exception {
    var staff=admin();
    var month=java.time.YearMonth.from(vn.moc.admin.Inventory.today()).toString();
    var path="/api/admin/employees/activity";
    mvc.perform(get(path).param("month",month).cookie(customer)).andExpect(status().isForbidden());
    long owner=db.queryForObject("SELECT id FROM app_user WHERE role='CUSTOMER'",Long.class);
    var order=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000","Test address","COD",
        List.of(new OrderInput.Line(1,1))));
    for(var state:List.of("CONFIRMED","SHIPPING","DELIVERED"))
      mvc.perform(patch("/api/admin/orders/"+order.id()).cookie(staff).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("status",state)))).andExpect(status().isOk());
    var cancelled=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000","Test address","COD",
        List.of(new OrderInput.Line(1,1))));
    cancellations.cancelByAdmin(cancelled.id(),db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1",Long.class),"Test");
    mvc.perform(get(path).param("month",month).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.entries[0].action").value("CANCEL"))
        .andExpect(jsonPath("$.entries[1].action").value("CONFIRM"))
        .andExpect(jsonPath("$.sales[0].confirmed").value(1))
        .andExpect(jsonPath("$.sales[0].revenue").value((int)order.total()));
    db.update("UPDATE app_user SET role='EMPLOYEE' WHERE id=?",owner);
    db.update("UPDATE staff_activity SET actor_id=?,actor_role='EMPLOYEE' WHERE action='CONFIRM'",owner);
    var url="/api/admin/shipper-payroll/"+owner;
    long commission=(order.total()*225+5000)/10000;
    for (double percent : new double[]{101,-1,2.251,2.25}) {
      var request=Map.of("basePay",100000,"perDeliveryPay",0,"revision",0,
          "terms",Map.of("mode","FIXED","commissionPercent",percent,"kpiBonus",1000));
      var result=mvc.perform(put(url).param("month",month).cookie(staff).with(csrf())
          .contentType("application/json").content(mapper.writeValueAsString(request)));
      if (percent!=2.25) result.andExpect(status().isBadRequest());
      else result.andExpect(status().isOk()).andExpect(jsonPath("$.breakdown.salesRevenue").value((int)order.total()))
          .andExpect(jsonPath("$.breakdown.commissionPay").value((int)commission))
          .andExpect(jsonPath("$.totalPay").value(101000+(int)commission));
    }
  }

  @BeforeEach
  void setup() throws Exception {
    when(moderation.screen(anyString())).thenReturn(ReviewModeration.Decision.PENDING);
    when(moderation.assess(anyString())).thenReturn(ReviewModeration.Decision.AUTO_APPROVED);
    db.update("TRUNCATE staff_activity, shop_order, stock_receipt CASCADE");
    db.update("DELETE FROM skin_profile");
    db.update("DELETE FROM auth_session");
    db.update("DELETE FROM auth_attempt_window");
    db.update("DELETE FROM shipper_payroll");
    db.update("DELETE FROM app_user WHERE role<>'ADMIN'");
    db.update("UPDATE product SET stock=30,active=TRUE");
    customer = register("customer@test.local");
  }

  @Test
  void staffExitRequiresHandoverAndRevokesSessions() throws Exception {
    var manager = admin();
    var worker = register("exit@test.local");
    long id = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='exit@test.local' RETURNING id",Long.class);
    approveTestStaff();
    String path = "/api/admin/staff/"+id+"/exit";
    mvc.perform(post(path).cookie(worker).with(csrf())).andExpect(status().isForbidden());
    db.update("UPDATE staff_shift SET clock_in=now() WHERE id=(SELECT min(id) FROM staff_shift WHERE user_id=?)",id);
    mvc.perform(post(path).cookie(manager).with(csrf())).andExpect(status().isBadRequest());
    db.update("UPDATE staff_shift SET clock_out=now() WHERE user_id=? AND clock_in IS NOT NULL",id);
    mvc.perform(post(path).cookie(manager).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get("/api/admin/staff/exits").cookie(manager)).andExpect(jsonPath("$[0].role").value("SHIPPER"));
    assertEquals("CUSTOMER",db.queryForObject("SELECT role FROM app_user WHERE id=?",String.class,id));
    assertEquals(0,db.queryForObject("SELECT count(*) FROM auth_session WHERE user_id=?",Integer.class,id));
    assertEquals(1,db.queryForObject("SELECT count(*) FROM staff_shift WHERE user_id=?",Integer.class,id));
    mvc.perform(post(path).cookie(manager).with(csrf())).andExpect(status().isNotFound());
  }

  private void approveTestStaff() {
    db.update("""
        INSERT INTO staff_profile(user_id,role,birth_date,citizen_id,tax_code,bank_name,bank_account,
          account_holder,position_name,status,reviewed_by,reviewed_at)
        SELECT id,role,'1999-01-01',lpad(id::text,12,'0'),lpad(id::text,10,'0'),'Test','00001','Test',role,'APPROVED',
          (SELECT min(id) FROM app_user WHERE role='ADMIN'),now()
        FROM app_user WHERE role IN ('SHIPPER','EMPLOYEE') AND email LIKE '%@test.local'
        ON CONFLICT DO NOTHING
        """);
    db.update("""
        INSERT INTO staff_shift(user_id,work_date,starts,ends)
        SELECT user_id,(now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + i,'00:00','24:00'
        FROM staff_profile CROSS JOIN generate_series(0,14) i ON CONFLICT DO NOTHING
        """);
  }

  @Test
  void approvalAndDailyAvailabilityApplyToExistingSessionsAndWrites() throws Exception {
    var admin = admin();
    var worker = register("onboarding@test.local");
    long id = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='onboarding@test.local' RETURNING id",Long.class);
    var today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    var details = Map.of("birthDate","1999-01-01","citizenId","000000000001","taxCode","0000000001",
        "bankName","Test","bankAccount","00001","accountHolder","Test","position","Shipper");
    var monday = today.plusWeeks(1).with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
    var days = monday.datesUntil(monday.plusDays(5)).toList();
    var shift = Map.of("dates",days,"starts","08:00","ends","16:00");
    String me = "/api/staff/me", review = "/api/admin/staff/" + id + "/review";
    mvc.perform(get(me).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get("/api/shipper/deliveries").cookie(worker)).andExpect(status().isForbidden());
    mvc.perform(get("/api/notifications").cookie(worker)).andExpect(status().isForbidden());
    for (var invalid : List.of(days.subList(0,4),days.stream().map(d -> d.minusWeeks(1)).toList(),
        List.of(monday,monday,monday.plusDays(2),monday.plusDays(3),monday.plusDays(4)),
        List.of(monday,monday.plusDays(1),monday.plusDays(2),monday.plusDays(3),monday.plusDays(7)))) {
      mvc.perform(put(me).cookie(worker).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("details",details,"shift",Map.of("dates",invalid,"starts","08:00","ends","16:00")))))
          .andExpect(status().isBadRequest());
    }
    mvc.perform(put(me).cookie(worker).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("details",details)))).andExpect(status().isBadRequest());
    mvc.perform(put(me).cookie(worker).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("details",details,"shift",shift))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.user.status").value("PENDING"));
    mvc.perform(post(me+"/shifts").cookie(worker).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(shift))).andExpect(status().isBadRequest());
    var other = register("otherworker@test.local");
    db.update("UPDATE app_user SET role='EMPLOYEE' WHERE email='otherworker@test.local'");
    for (String field : List.of("citizenId","taxCode")) {
      var copy = new java.util.HashMap<>(details);
      copy.put(field,field.equals("citizenId") ? "000000000002" : "0000000002");
      mvc.perform(put(me).cookie(other).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("details",copy,"shift",shift)))).andExpect(status().isConflict());
    }
    // Move the synthetic roster into the delivery window after testing registration.
    db.update("UPDATE staff_shift SET work_date=work_date-? WHERE user_id=?",
        (int)java.time.temporal.ChronoUnit.DAYS.between(today.plusDays(1),monday),id);
    String approve = mapper.writeValueAsString(Map.of("approve",true,"revision",1));
    mvc.perform(post(review).cookie(worker).with(csrf()).contentType("application/json").content(approve))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/shipper/deliveries").cookie(worker)).andExpect(status().isForbidden());
    mvc.perform(post(review).cookie(admin).with(csrf()).contentType("application/json").content(approve))
        .andExpect(status().isOk()).andExpect(jsonPath("$.user.status").value("APPROVED"));
    mvc.perform(post(review).cookie(admin).with(csrf()).contentType("application/json").content(approve))
        .andExpect(status().isConflict());
    mvc.perform(get("/api/shipper/deliveries").cookie(worker)).andExpect(status().isOk());
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'",Long.class);
    long order = orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000",
        "Synthetic delivery address","COD",List.of(new OrderInput.Line(1,1)))).id();
    db.update("UPDATE shop_order SET status='CONFIRMED' WHERE id=?",order);
    db.update("UPDATE moc_delivery_promise SET min_days=1,max_days=3 WHERE order_id=?",order);
    String path = "/api/admin/orders/" + order + "/delivery";
    mvc.perform(get(path+"/candidates").cookie(admin)).andExpect(status().isOk())
        .andExpect(jsonPath("$.shippers[0].id").value(id)).andExpect(jsonPath("$.shippers[0].citizenId").doesNotExist());
    long middle = db.queryForObject("SELECT id FROM staff_shift WHERE user_id=? AND work_date=?",Long.class,id,today.plusDays(2));
    mvc.perform(post(me+"/shifts/"+middle+"/leave").cookie(worker).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("reason","Test")))).andExpect(status().isOk());
    mvc.perform(get(path+"/candidates").cookie(admin)).andExpect(jsonPath("$.shippers[0].id").value(id));
    String assign = mapper.writeValueAsString(Map.of("shipperId",id));
    mvc.perform(post("/api/admin/staff/"+id+"/shifts/"+middle+"/leave").cookie(admin).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("approve",false))))
        .andExpect(status().isOk());
    mvc.perform(put(path).cookie(admin).with(csrf()).contentType("application/json").content(assign))
        .andExpect(status().isOk());
    mvc.perform(post(review).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("approve",false,"feedback","Test","revision",4))))
        .andExpect(status().isOk());
    mvc.perform(get("/api/orders/"+order+"/delivery").cookie(worker)).andExpect(status().isForbidden());
    mvc.perform(get(path+"/candidates").cookie(admin)).andExpect(jsonPath("$.shippers").isEmpty());
  }

  @Test
  void adminAddsSupplementaryShiftsWithoutUsingUpWeeklyRegistration() throws Exception {
    var admin = admin();
    var worker = register("extra-shift@test.local");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='extra-shift@test.local'");
    approveTestStaff();
    long id = db.queryForObject("SELECT id FROM app_user WHERE email='extra-shift@test.local'",Long.class);
    db.update("DELETE FROM staff_shift WHERE user_id=?",id);
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'",Long.class);
    long order = orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000",
        "Synthetic delivery address","COD",List.of(new OrderInput.Line(1,1)),"HCM",null,null,null)).id();
    var today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    var monday = today.plusWeeks(1).with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
    String path = "/api/admin/staff/"+id+"/shifts", candidates = "/api/admin/orders/"+order+"/delivery/candidates";
    java.util.function.Function<List<LocalDate>,Map<String,Object>> body = dates ->
        Map.of("dates",dates,"starts","08:00","ends","17:00","reason","Thiếu người");
    var valid = body.apply(List.of(today.plusDays(1),today.plusDays(2)));
    String mine = "/api/staff/me/shifts";
    mvc.perform(get(candidates).cookie(admin)).andExpect(jsonPath("$.shippers").isEmpty());
    mvc.perform(post(path).cookie(worker).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(valid))).andExpect(status().isForbidden());
    var blank = new java.util.HashMap<>(valid);
    blank.put("reason"," ");
    var reversed = new java.util.HashMap<>(valid);
    reversed.put("ends","07:00");
    for (var invalid : List.of(blank,reversed,body.apply(List.of()),body.apply(List.of(today.minusDays(1))),
        body.apply(List.of(today.plusDays(1),today.plusDays(1))),
        body.apply(today.plusDays(1).datesUntil(today.plusDays(9)).toList())))
      mvc.perform(post(path).cookie(admin).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(invalid))).andExpect(status().isBadRequest());
    db.update("UPDATE staff_profile SET status='PENDING' WHERE user_id=?",id);
    mvc.perform(post(path).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(valid))).andExpect(status().isBadRequest());
    db.update("UPDATE staff_profile SET status='APPROVED' WHERE user_id=?",id);
    mvc.perform(post(path).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(valid))).andExpect(status().isOk())
        .andExpect(jsonPath("$.shifts.length()").value(2)).andExpect(jsonPath("$.shifts[0].note").value("Thiếu người"))
        .andExpect(jsonPath("$.shifts[0].addedBy").isNotEmpty());
    mvc.perform(get(candidates).cookie(admin)).andExpect(jsonPath("$.shippers[0].id").value(id));
    // An overlap on one day rejects the whole request.
    mvc.perform(post(path).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(body.apply(List.of(today.plusDays(2),today.plusDays(3))))))
        .andExpect(status().isBadRequest());
    assertEquals(2,db.queryForObject("SELECT count(*) FROM staff_shift WHERE user_id=?",Integer.class,id));
    db.update("DELETE FROM staff_shift WHERE user_id=?",id);
    mvc.perform(post(path).cookie(admin).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(body.apply(List.of(monday.plusDays(6)))))).andExpect(status().isOk());
    mvc.perform(post(mine).cookie(worker).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(
        Map.of("dates",monday.plusDays(2).datesUntil(monday.plusDays(7)).toList(),"starts","08:00","ends","17:00"))))
        .andExpect(status().isBadRequest());
    mvc.perform(post(mine).cookie(worker).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(
        Map.of("dates",monday.datesUntil(monday.plusDays(5)).toList(),"starts","08:00","ends","17:00"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.shifts.length()").value(6))
        .andExpect(jsonPath("$.shifts[1].addedBy").doesNotExist());
  }

  @Test
  void attendanceIsPersonalAndCannotBeOverwritten() throws Exception {
    var staff = admin();
    var courier = register("attendance@test.local");
    var other = register("colleague@test.local");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email IN ('attendance@test.local','colleague@test.local')");
    approveTestStaff();
    long id = db.queryForObject("SELECT id FROM app_user WHERE email='attendance@test.local'",Long.class);
    long shift = db.queryForObject("SELECT min(id) FROM staff_shift WHERE user_id=?",Long.class,id);
    String path = "/api/staff/me/shifts/"+shift;
    mvc.perform(post(path+"/in").cookie(other).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(post(path+"/out").cookie(courier).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(post(path+"/in").cookie(courier).with(csrf())).andExpect(status().isOk());
    mvc.perform(post(path+"/in").cookie(courier).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(post(path+"/out").cookie(courier).with(csrf())).andExpect(status().isOk());
    mvc.perform(post(path+"/out").cookie(courier).with(csrf())).andExpect(status().isBadRequest());
    mvc.perform(get("/api/admin/staff/"+id).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.shifts[14].workedMinutes").value(0));
    mvc.perform(get("/api/admin/staff/"+id).cookie(other)).andExpect(status().isForbidden());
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
  void passwordResetOnlySendsToCustomersAndRevokesEverySession() throws Exception {
    String path = "/api/auth/password-reset";
    var messages = new LinkedBlockingQueue<org.springframework.mail.SimpleMailMessage>();
    org.mockito.Mockito.doAnswer(invocation -> {
      messages.add(invocation.getArgument(0));
      return null;
    }).when(mail).send(org.mockito.ArgumentMatchers.any(org.springframework.mail.SimpleMailMessage.class));
    var second = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
        .content("{\"email\":\"customer@test.local\",\"password\":\"Customer123!\"}"))
        .andExpect(status().isOk()).andReturn().getResponse().getCookie("MOC_AUTH");
    mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
    for (String email : List.of("unknown@test.local", "admin@test.local", "customer@test.local")) {
      mvc.perform(post(path).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("email", email)))).andExpect(status().isNoContent());
    }
    var email = messages.poll(5, TimeUnit.SECONDS);
    assertThat(email).isNotNull();
    assertThat(email.getTo()).containsExactly("customer@test.local");
    assertThat(messages).isEmpty();
    String url = email.getText().lines().filter(line -> line.startsWith("https://moc.test/reset-password#token="))
        .findFirst().orElseThrow(() -> new AssertionError("Expected reset link"));
    String token = java.net.URI.create(url).getFragment().substring("token=".length());
    String body = mapper.writeValueAsString(Map.of("token", token, "password", "SyntheticNew123!"));
    mvc.perform(post(path + "/confirm").with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/auth/me").cookie(customer)).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isUnauthorized());
    mvc.perform(post(path + "/confirm").with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isBadRequest());
    mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
        .content("{\"email\":\"customer@test.local\",\"password\":\"Customer123!\"}"))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
        .content("{\"email\":\"customer@test.local\",\"password\":\"SyntheticNew123!\"}"))
        .andExpect(status().isOk());
  }

  @Test
  @Transactional
  void homepageAdvertisementFollowsScheduleAndVisibility() throws Exception {
    String publicPath = "/api/advertisements/current";
    String adminPath = "/api/admin/advertisements";
    var now = db.queryForObject("SELECT CURRENT_TIMESTAMP", (row, index) -> row.getObject(1, OffsetDateTime.class));
    var first = Map.of("productId", 1,
        "startsAt", now.minusHours(1).toString(), "endsAt", now.plusHours(1).toString());
    var later = Map.of("productId", 2,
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
        .andExpect(jsonPath("$.productId").value(1)).andExpect(jsonPath("$.advertisedPrice").doesNotExist())
        .andExpect(jsonPath("$.sellingPrice").value(sellingPrice));

    for (int hour : new int[]{1, -1, -3}) {
      db.update("UPDATE product SET list_price=200000,discount_percent=25,discount_starts_at=?,discount_ends_at=? WHERE id=1",
          now.plusHours(hour), now.plusHours(hour+2));
      int expected = hour == -1 ? 150000 : 200000;
      mvc.perform(get(publicPath)).andExpect(jsonPath("$.sellingPrice").value(expected));
      mvc.perform(get("/api/products/1")).andExpect(jsonPath("$.price").value(expected));
      mvc.perform(get("/api/products/availability").param("ids","1")).andExpect(jsonPath("$[0].price").value(expected));
    }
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
    approveTestStaff();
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
    mvc.perform(get("/api/admin/orders").param("actionStatus", "PICKUP_ASSIGNMENT").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].actionStatus").value("PICKUP_ASSIGNMENT"));
    mvc.perform(get("/api/admin/exchanges").param("status", "PICKUP_ASSIGNMENT").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(exchange));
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
    mvc.perform(get("/api/admin/orders").param("actionStatus", "PICKUP_ASSIGNMENT").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(exchange))
        .andExpect(jsonPath("$[0].orderId").value(order.id()))
        .andExpect(jsonPath("$[0].recipient").value(contact.get("recipient")))
        .andExpect(jsonPath("$[0].phone").value(contact.get("phone")))
        .andExpect(jsonPath("$[0].address").value(contact.get("address")))
        .andExpect(jsonPath("$[0].returnPickupDate").value(requestDate.toString()));
    var revisedPickupDate = pickupDate.plusDays(1);
    for (int replay = 0; replay < 2; replay++) {
      mvc.perform(post("/api/shipper/exchange-pickups/" + exchange + "/failed")
          .cookie(pickupShipper).with(csrf()).contentType("application/json")
          .content("{\"reason\":\"Synthetic pickup failure\"}")).andExpect(status().isNoContent());
    }
    mvc.perform(get("/api/notifications").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("EXCHANGE_PICKUP_FAILED"))
        .andExpect(jsonPath("$.items[0].exchangeId").value(exchange))
        .andExpect(jsonPath("$.items[?(@.kind == 'EXCHANGE_PICKUP_FAILED')]").value(org.hamcrest.Matchers.hasSize(1)));
    mvc.perform(put(adminPath + "/pickup").cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", pickupShipperId, "pickupDate", revisedPickupDate.toString()))))
        .andExpect(status().isNoContent());
    mvc.perform(get(path + "/exchanges").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].returnPickupDate").value(revisedPickupDate.toString()));
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(pickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].returnPickupDate").value(revisedPickupDate.toString()));
    mvc.perform(get("/api/shipper/exchange-pickups").cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/notifications").cookie(pickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].exchangeId").value(exchange))
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.contains(
            "EXCHANGE_PICKUP_ASSIGNED", "EXCHANGE_PICKUP_ASSIGNED")));
    mvc.perform(get("/api/notifications").cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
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
    mvc.perform(get("/api/shipper/exchange-pickups").param("exchangeId", Long.toString(exchange)).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(exchange));
    mvc.perform(get("/api/shipper/exchange-pickups").param("exchangeId", Long.toString(exchange)).cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get("/api/shipper/exchange-pickups").param("includeCompleted", "true").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(exchange))
        .andExpect(jsonPath("$[0].returnPickedUpAt").doesNotExist());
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
    String historyPath = "/api/shipper/exchange-pickups";
    String pickedUpId = Long.toString(nextExchange);
    mvc.perform(get(historyPath).param("exchangeId", pickedUpId).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get(historyPath).param("completed", "true").param("exchangeId", pickedUpId).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(nextExchange))
        .andExpect(jsonPath("$[0].returnPickedUpAt").isNotEmpty());
    mvc.perform(get(historyPath).param("completed", "true").param("exchangeId", pickedUpId).cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get(historyPath).param("includeCompleted", "true").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].id").value(nextExchange)).andExpect(jsonPath("$[0].returnPickedUpAt").isNotEmpty());
    mvc.perform(get(historyPath).param("includeCompleted", "true").cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    String inspectionQueue = "/api/admin/exchanges";
    mvc.perform(get(inspectionQueue).param("status", "AWAITING_INSPECTION").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(nextExchange))
        .andExpect(jsonPath("$[0].hasPickupPhoto").value(true));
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
    mvc.perform(get(inspectionQueue).param("status", "AWAITING_INSPECTION").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get(historyPath).param("completed", "true").param("exchangeId", pickedUpId).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(nextExchange));
    mvc.perform(get("/api/admin/orders").param("actionStatus", "REPLACEMENT_ASSIGNMENT").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].actionStatus").value("REPLACEMENT_ASSIGNMENT"));
    mvc.perform(get("/api/notifications").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("EXCHANGE_REPLACEMENT_PENDING"));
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
    mvc.perform(get("/api/admin/orders").param("actionStatus", "REPLACEMENT_ASSIGNMENT").cookie(staff))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/notifications").cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("EXCHANGE_REPLACEMENT_ASSIGNED"));
    mvc.perform(get("/api/shipper/exchange-deliveries").param("exchangeId", Long.toString(nextExchange)).cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(nextExchange));
    mvc.perform(get("/api/shipper/exchange-deliveries").param("exchangeId", Long.toString(nextExchange)).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    String shipperDetail = "/api/shipper/exchanges/" + nextExchange;
    mvc.perform(get(shipperDetail).param("task", "delivery").cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(nextExchange))
        .andExpect(jsonPath("$.orderId").value(order.id())).andExpect(jsonPath("$.actionable").value(true))
        .andExpect(jsonPath("$.contact.address").value(contact.get("address")))
        .andExpect(jsonPath("$.lines[0].replacementProductId").value(1));
    mvc.perform(get(shipperDetail).param("task", "pickup").cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$.task").value("pickup"))
        .andExpect(jsonPath("$.completedAt").isNotEmpty()).andExpect(jsonPath("$.actionable").value(false));
    mvc.perform(get(shipperDetail).param("task", "delivery").cookie(pickupShipper)).andExpect(status().isNotFound());
    mvc.perform(get(shipperDetail + "/order").cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(order.id())).andExpect(jsonPath("$.items[0].productId").value(2))
        .andExpect(jsonPath("$.payment").doesNotExist()).andExpect(jsonPath("$.address").doesNotExist());
    mvc.perform(get(shipperDetail + "/order").cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get("/api/shipper/exchanges/" + exchange + "/order").cookie(otherPickupShipper))
        .andExpect(status().isNotFound());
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
    mvc.perform(get("/api/notifications").cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].exchangeId").value(nextExchange))
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.contains(
            "EXCHANGE_REPLACEMENT_RESCHEDULED", "EXCHANGE_REPLACEMENT_ASSIGNED")));
    mvc.perform(get("/api/notifications").cookie(pickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.not(
            org.hamcrest.Matchers.hasItem("EXCHANGE_REPLACEMENT_RESCHEDULED"))));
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
    mvc.perform(get(deliveriesPath).param("includeCompleted", "true").cookie(otherPickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(nextExchange))
        .andExpect(jsonPath("$[0].deliveredAt").isNotEmpty());
    mvc.perform(get(deliveriesPath).param("includeCompleted", "true").param("exchangeId", Long.toString(nextExchange)).cookie(pickupShipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get(shipperDetail).cookie(otherPickupShipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.completedAt").isNotEmpty()).andExpect(jsonPath("$.actionable").value(false));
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
    while (reviewWorker.runNext()) { }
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
    if ("HCM".equals(zone)) {
      mvc.perform(get(rejectedPath).cookie(staff)).andExpect(status().isOk())
          .andExpect(jsonPath("$.rejectedReturnStatus").value("AWAITING_RETURN_TO_CUSTOMER"));
      mvc.perform(get("/api/admin/exchanges").param("status", "AWAITING_RETURN_TO_CUSTOMER").cookie(staff))
          .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(rejectedId));
      for (int attempt = 0; attempt < 2; attempt++) {
        mvc.perform(patch(rejectedPath).cookie(staff).with(csrf()).contentType("application/json")
            .content("{\"status\":\"RETURNED_TO_CUSTOMER\",\"note\":\"Synthetic return receipt\"}"))
            .andExpect(status().isNoContent());
      }
      mvc.perform(get(rejectedPath).cookie(staff)).andExpect(status().isOk())
          .andExpect(jsonPath("$.rejectedReturnStatus").value("RETURNED_TO_CUSTOMER"));
    }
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
    var today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
    String made = today.minusDays(30).toString();
    String expiry = today.plusYears(1).toString();
    String manual = mapper.writeValueAsString(Map.of("requestKey", UUID.randomUUID(), "supplierId", supplierId,
        "items", List.of(Map.of("productId", 1, "quantity", 2, "code", " LOT-1 ", "made", made, "expiry", expiry))));
    mvc.perform(post(path).cookie(customer).with(csrf()).contentType("application/json").content(manual))
        .andExpect(status().isForbidden());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(manual))
          .andExpect(status().isOk()).andExpect(jsonPath("$.summary.quantity").value(2))
          .andExpect(jsonPath("$.summary.supplierName").value(supplierName))
          .andExpect(jsonPath("$.items[0].sku").value(sku))
          .andExpect(jsonPath("$.items[0].code").value("LOT-1"))
          .andExpect(jsonPath("$.items[0].expiry").value(expiry));
    }
    assertThat(db.queryForObject("""
        SELECT count(*) FROM stock_lot l JOIN product p ON p.id=l.product_id
        WHERE l.product_id=1 AND l.receipt_id IS NOT NULL AND l.quantity=2 AND l.unit_cost=p.cost_price
        """, Integer.class)).isEqualTo(1);
    for (var change : List.of(Map.entry("code", " "), Map.entry("made", ""), Map.entry("expiry", ""),
        Map.entry("made", today.plusDays(1).toString()), Map.entry("made", expiry),
        Map.entry("expiry", today.minusDays(1).toString()))) {
      var badLot = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(manual);
      badLot.put("requestKey", UUID.randomUUID().toString());
      ((com.fasterxml.jackson.databind.node.ObjectNode) badLot.path("items").get(0)).put(change.getKey(), change.getValue());
      mvc.perform(post(path).cookie(staff).with(csrf()).contentType("application/json").content(badLot.toString()))
          .andExpect(status().isBadRequest());
    }
    for (long invalidId : List.of(2L, Long.MAX_VALUE)) {
      String invalid = mapper.writeValueAsString(Map.of("requestKey", UUID.randomUUID(), "supplierId", supplierId,
          "items", List.of(Map.of("productId", 1, "quantity", 3, "code", "LOT-2", "made", made, "expiry", expiry),
              Map.of("productId", invalidId, "quantity", 1, "code", "LOT-3", "made", made, "expiry", expiry))));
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
  void skinPhotoRelayNeedsNoSessionOrCsrf() throws Exception {
    mvc.perform(post("/api/internal/skin-photo/quality").contentType("image/jpeg").content(new byte[] {1}))
        .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("not_found"));
  }

  private List<String> reviewNotices(long orderId) {
    return db.queryForList("""
        SELECT kind FROM order_notification WHERE order_id=? AND audience='ADMIN' AND category='REVIEW' ORDER BY id
        """, String.class, orderId);
  }

  private long pendingReview() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
    mvc.perform(post("/api/orders/" + order.id() + "/reviews").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("productId", 1, "rating", 5, "content", "Synthetic review"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.reviews[0].visible").value(false));
    return order.id();
  }

  private Map<String, Object> moderationRow(long orderId) {
    return db.queryForMap("""
        SELECT visible,moderation_status AS status,moderation_attempts::int AS attempts,
          round(extract(epoch FROM moderation_next_at-CURRENT_TIMESTAMP)/60)::int AS minutes
        FROM verified_order_review WHERE order_id=?
        """, orderId);
  }

  @Test
  void slowModerationRetriesThenPublishesReview() throws Exception {
    long id = pendingReview();
    when(moderation.assess(anyString())).thenReturn(ReviewModeration.Decision.PENDING,
        ReviewModeration.Decision.AUTO_APPROVED);
    assertThat(reviewWorker.runNext()).isTrue();
    assertThat(moderationRow(id)).containsEntry("status", "PENDING").containsEntry("minutes", 1);
    assertThat(reviewWorker.runNext()).isFalse();
    db.update("UPDATE verified_order_review SET moderation_next_at=CURRENT_TIMESTAMP");
    assertThat(reviewWorker.runNext()).isTrue();
    assertThat(moderationRow(id)).containsEntry("status", "AUTO_APPROVED").containsEntry("visible", true);
    assertThat(reviewNotices(id)).containsExactly("REVIEW_SUBMITTED");
  }

  @Test
  void exhaustedModerationWaitsForStaff() throws Exception {
    long id = pendingReview();
    when(moderation.assess(anyString())).thenReturn(ReviewModeration.Decision.PENDING);
    for (int minutes : new int[] {1, 3, 5, 10}) {
      assertThat(reviewWorker.runNext()).isTrue();
      assertThat(moderationRow(id)).containsEntry("status", "PENDING").containsEntry("minutes", minutes);
      db.update("UPDATE verified_order_review SET moderation_next_at=CURRENT_TIMESTAMP");
    }
    assertThat(reviewNotices(id)).isEmpty();
    assertThat(reviewWorker.runNext()).isTrue();
    assertThat(moderationRow(id)).containsEntry("status", "CHECK_UNAVAILABLE").containsEntry("visible", false)
        .containsEntry("attempts", 5);
    assertThat(reviewWorker.runNext()).isFalse();
    assertThat(reviewNotices(id)).containsExactly("REVIEW_PENDING");
  }

  @Test
  void staffDecisionDuringModerationIsKept() throws Exception {
    long id = pendingReview();
    Cookie staff = admin();
    mvc.perform(get("/api/admin/reviews").param("filter", "pending").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].moderationStatus").value("PENDING"));
    when(moderation.assess(anyString())).thenAnswer(call -> {
      mvc.perform(patch("/api/admin/reviews/" + id + "/1").cookie(staff).with(csrf())
          .contentType("application/json").content("{\"visible\":false}")).andExpect(status().isNoContent());
      return ReviewModeration.Decision.AUTO_APPROVED;
    });
    assertThat(reviewWorker.runNext()).isTrue();
    assertThat(moderationRow(id)).containsEntry("status", "STAFF_HIDDEN").containsEntry("visible", false);
    assertThat(reviewWorker.runNext()).isFalse();
  }

  @Test
  void adminModeratesReviewAndRevokesDisabledCustomerSessions() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    String eligibility = "/api/products/1/review-eligibility";
    mvc.perform(get(eligibility)).andExpect(status().isUnauthorized());
    mvc.perform(get(eligibility).cookie(customer))
        .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(org.hamcrest.Matchers.nullValue()));
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP-INTERVAL '8 days' WHERE id=?", order.id());
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    mvc.perform(get(eligibility).cookie(customer))
        .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(order.id()));
    mvc.perform(get(eligibility).cookie(register("review-outsider@test.local")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(org.hamcrest.Matchers.nullValue()));
    when(moderation.assess("Synthetic review")).thenReturn(ReviewModeration.Decision.FLAGGED);
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post("/api/orders/" + order.id() + "/reviews").cookie(customer).with(csrf()).contentType("application/json")
          .content(mapper.writeValueAsString(Map.of("productId", 1, "rating", 5, "content", "Synthetic review"))))
          .andExpect(status().isOk()).andExpect(jsonPath("$.reviews[0].visible").value(false));
    }
    verify(moderation, never()).assess(anyString());
    assertThat(reviewNotices(order.id())).isEmpty();
    assertThat(reviewWorker.runNext()).isTrue();
    assertThat(reviewWorker.runNext()).isFalse();
    verify(moderation).assess("Synthetic review");
    mvc.perform(get(eligibility).cookie(customer))
        .andExpect(status().isOk()).andExpect(jsonPath("$.orderId").value(org.hamcrest.Matchers.nullValue()));
    mvc.perform(get("/api/products/1/verified-reviews")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/products/1")).andExpect(status().isOk()).andExpect(jsonPath("$.reviewSummary.count").value(0));
    Cookie staff = admin();
    mvc.perform(get("/api/admin/reviews").param("filter", "hidden").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].visible").value(false));
    var pendingReview = mvc.perform(get("/api/notifications").param("category", "REVIEW").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.unreadByCategory.ORDER").value(2))
        .andExpect(jsonPath("$.unreadByCategory.REVIEW").value(1))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].kind").value("REVIEW_PENDING")).andReturn();
    long reviewNotification = mapper.readTree(pendingReview.getResponse().getContentAsString())
        .path("items").get(0).path("id").asLong();
    mvc.perform(post("/api/notifications/" + reviewNotification + "/read").cookie(staff).with(csrf()))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/notifications").param("category", "ORDER").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.unreadByCategory.REVIEW").value(0))
        .andExpect(jsonPath("$.items.length()").value(2)).andExpect(jsonPath("$.items[0].category").value("ORDER"));
    mvc.perform(patch("/api/admin/reviews/" + order.id() + "/1").cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("visible", true))))
        .andExpect(status().isNoContent());
    mvc.perform(get("/api/admin/customers").param("q", "customer").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].orderCount").value(1));
    mvc.perform(get("/api/admin/reviews").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].visible").value(true));
    mvc.perform(get("/api/admin/reviews").param("orderId", Long.toString(order.id())).cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].orderId").value(order.id()));
    mvc.perform(get("/api/admin/reviews").param("orderId", Long.toString(order.id() + 1)).cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get("/api/notifications").param("category", "REVIEW").cookie(customer))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    String readAll = "/api/notifications/read-all";
    mvc.perform(post(readAll).cookie(staff)).andExpect(status().isForbidden());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(readAll).cookie(staff).with(csrf())).andExpect(status().isNoContent());
    }
    mvc.perform(get("/api/notifications").param("limit", "1").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(0))
        .andExpect(jsonPath("$.unreadByCategory.ORDER").value(0))
        .andExpect(jsonPath("$.unreadByCategory.REVIEW").value(0));
    mvc.perform(get("/api/notifications").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.unreadByCategory.REVIEW").value(0));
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
    payload.put("listPrice", 200001);
    payload.put("costPrice", 130000);
    payload.put("discountPercent", 50);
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
        .andExpect(jsonPath("$.supplier.id").value(2)).andExpect(jsonPath("$.stock").value(0))
        .andExpect(jsonPath("$.costPrice").value(130000)).andExpect(jsonPath("$.price").value(100001)).andReturn();
    long id = mapper.readTree(response.getResponse().getContentAsString()).path("id").asLong();
    mvc.perform(get("/api/products/" + id)).andExpect(status().isOk())
        .andExpect(jsonPath("$.galleryImageUrls[0]").value("/images/angle.webp"))
        .andExpect(jsonPath("$.galleryImageUrls[1]").value("/images/detail.webp"))
        .andExpect(jsonPath("$.listPrice").value(200001))
        .andExpect(jsonPath("$.discountPercent").value(50))
        .andExpect(jsonPath("$.price").value(100001))
        .andExpect(jsonPath("$.costPrice").doesNotHaveJsonPath());
    mvc.perform(get("/api/products/availability").param("ids", String.valueOf(id)))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].price").value(100001));

    String path = "/api/admin/products/" + id;
    payload.remove("galleryImageUrls");
    payload.remove("supplierId");
    payload.remove("listPrice");
    payload.remove("costPrice");
    payload.remove("discountPercent");
    payload.put("price", 100001);
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.galleryImageUrls.length()").value(2))
        .andExpect(jsonPath("$.supplier.id").value(2)).andExpect(jsonPath("$.stock").value(0))
        .andExpect(jsonPath("$.discountPercent").value(50)).andExpect(jsonPath("$.costPrice").value(130000));
    payload.putArray("galleryImageUrls").add("/images/../bad.webp");
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isBadRequest());
    payload.putArray("galleryImageUrls");
    payload.put("supplierId", 3);
    payload.put("listPrice", 150000);
    payload.put("discountPercent", 20);
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.galleryImageUrls.length()").value(0))
        .andExpect(jsonPath("$.supplier.id").value(3)).andExpect(jsonPath("$.price").value(120000));
    assertThat(db.queryForList("SELECT detail FROM staff_activity WHERE action='PRICE' AND target_id=?",String.class,id))
        .singleElement().asString().contains("100.001₫ → 120.000₫","50% → 20%");
    var start = OffsetDateTime.now().plusDays(1);
    payload.put("discountStartsAt",start.toString());
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isBadRequest());
    payload.put("discountEndsAt",start.plusHours(1).toString());
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(payload.toString()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(150000))
        .andExpect(jsonPath("$.discountPercent").value(20)).andExpect(jsonPath("$.discountEndsAt").exists());
  }

  @Test
  void adminCanSuggestTheNextSkuInProductCategory() throws Exception {
    String path = "/api/admin/products/sku-suggestion";
    String category = db.queryForObject("SELECT category_id::text FROM product WHERE sku='MOC-SE-001'", String.class);
    mvc.perform(get(path).param("categoryId", category).cookie(customer)).andExpect(status().isForbidden());
    Cookie staff = admin();
    mvc.perform(get(path).param("categoryId", category).cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.sku").value("MOC-SE-003"));
    mvc.perform(get(path).param("categoryId", String.valueOf(Long.MAX_VALUE)).cookie(staff))
        .andExpect(status().isBadRequest());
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
    String inboxPath = "/api/guest/orders/notifications";
    mvc.perform(get(inboxPath)).andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(0));
    mvc.perform(get(inboxPath).cookie(new Cookie(receipt.getName(), UUID.randomUUID().toString())))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get(inboxPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.unread").value(0));
    mvc.perform(patch("/api/admin/orders/" + id).cookie(admin()).with(csrf())
        .contentType("application/json").content("{\"status\":\"CONFIRMED\"}"))
        .andExpect(status().isOk());
    var inbox = mvc.perform(get(path + "/notifications").cookie(legacyReceipt))
        .andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(1))
        .andExpect(jsonPath("$.items[0].kind").value("ORDER_CONFIRMED")).andReturn();
    long notification = mapper.readTree(inbox.getResponse().getContentAsString()).path("items").get(0).path("id").asLong();
    mvc.perform(post(inboxPath + "/read-all").with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get(inboxPath).cookie(receipt)).andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(1));
    mvc.perform(post(path + "/notifications/read-all").cookie(legacyReceipt).with(csrf()))
        .andExpect(status().isNoContent());
    mvc.perform(get(inboxPath).cookie(receipt)).andExpect(status().isOk()).andExpect(jsonPath("$.unread").value(0));
    String readPath = inboxPath + "/" + notification + "/read";
    mvc.perform(post(readPath).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(post(readPath).cookie(receipt)).andExpect(status().isForbidden());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(readPath).cookie(receipt).with(csrf())).andExpect(status().isNoContent());
    }
    mvc.perform(get(inboxPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.unread").value(0)).andExpect(jsonPath("$.items[0].read").value(true));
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
    mvc.perform(get(inboxPath).cookie(receipt)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get("/api/notifications").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].orderId").value(id));
    mvc.perform(get("/api/notifications").cookie(register("unrelated-notifications@test.local")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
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
    mvc.perform(get(path + "/notifications").cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.unread").value(0));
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
    assertThat(online.actionStatus()).isNull();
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
  @Transactional
  void approvedPaymentReportConfirmsOrderAndAllowsDelivery() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567",
        "Test delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
    var picture = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(12, 8, BufferedImage.TYPE_INT_RGB), "PNG", picture);
    String path = "/orders/" + order.id() + "/disputes";
    mvc.perform(multipart("/api" + path).file(new MockMultipartFile("photo", "payment.png", "image/png", picture.toByteArray()))
        .param("kind", "PAYMENT").param("note", "Giao dịch TEST").cookie(customer).with(csrf()))
        .andExpect(status().isNoContent());
    Long id = db.queryForObject("SELECT id FROM order_dispute WHERE order_id=?", Long.class, order.id());
    db.update("UPDATE shop_order SET payment_expires_at=CURRENT_TIMESTAMP-INTERVAL '1 minute' WHERE id=?", order.id());
    var staff = admin();
    mvc.perform(get("/api/admin/orders").param("actionStatus", "PAYMENT_DISPUTE").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(order.id()))
        .andExpect(jsonPath("$[0].disputeStatus").value("PAYMENT"));
    mvc.perform(multipart("/api/admin" + path + "/" + id + "/decision")
        .param("approve", "true").param("note", "Đã kiểm tra").cookie(staff).with(csrf()))
        .andExpect(status().isNoContent());
    cancellations.expire(order.id());
    mvc.perform(get("/api/admin/orders").param("actionStatus", "PAYMENT_DISPUTE").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    mvc.perform(get("/api" + path).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].state").value("APPROVED"));
    mvc.perform(get("/api/orders/" + order.id()).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.payment.status").value("PAID"));
    register("payment-courier@test.local");
    long courier = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='payment-courier@test.local' RETURNING id", Long.class);
    approveTestStaff();
    mvc.perform(put("/api/admin/orders/" + order.id() + "/delivery").cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("shipperId", courier))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.shipperId").value(courier));
  }

  @Test
  @Transactional
  void employeeDirectoryProtectsIdentityAndTracksRoleChanges() throws Exception {
    var staff = admin();
    String base = "/api/admin/employees";
    String search = base + "/customers?q=directory";
    register("directory@test.local");
    mvc.perform(get(search).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get(search).cookie(staff)).andExpect(jsonPath("$[0].email").value("directory@test.local"));
    mvc.perform(post(base).cookie(staff).with(csrf()).contentType("application/json")
        .content("{\"email\":\"directory@test.local\"}")).andExpect(status().isNoContent());
    mvc.perform(get(search).cookie(staff)).andExpect(jsonPath("$").isEmpty());
    approveTestStaff();
    mvc.perform(get(base).cookie(staff)).andExpect(jsonPath("$[0].citizenIdLast4").value(org.hamcrest.Matchers.matchesPattern("[0-9]{4}")))
        .andExpect(jsonPath("$[0].citizenId").doesNotExist()).andExpect(jsonPath("$[0].bankAccount").doesNotExist());
    long id = db.queryForObject("SELECT id FROM app_user WHERE email='directory@test.local'",Long.class);
    mvc.perform(delete(base+"/"+id).cookie(staff).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get(search).cookie(staff)).andExpect(jsonPath("$[0].id").value(id));
  }

  @Test
  @Transactional
  void customerPaymentReportHoldsExpiryAndOnlyAdminDecides() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567",
        "Test delivery address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
    var staff = admin();
    register("employee@test.local");
    mvc.perform(post("/api/admin/employees").cookie(staff).with(csrf()).contentType("application/json")
        .content("{\"email\":\"employee@test.local\"}")).andExpect(status().isNoContent());
    var login = mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
        .content("{\"email\":\"employee@test.local\",\"password\":\"Customer123!\"}"))
        .andExpect(status().isOk()).andReturn();
    var employee = new Cookie("MOC_AUTH", login.getResponse().getHeader("Set-Cookie").split(";", 2)[0].split("=", 2)[1]);
    mvc.perform(get("/api/admin/orders").cookie(employee)).andExpect(status().isForbidden());
    approveTestStaff();
    mvc.perform(get("/api/admin/orders").cookie(employee)).andExpect(status().isOk());
    mvc.perform(get("/api/admin/staff").cookie(employee)).andExpect(status().isForbidden());
    String customerPath = "/api/orders/" + order.id() + "/disputes";
    String staffPath = "/api/admin/orders/" + order.id() + "/disputes";
    mvc.perform(multipart(customerPath).param("kind", "PAYMENT").param("note", "Mã giao dịch TEST")
        .cookie(customer).with(csrf())).andExpect(status().isBadRequest());
    var picture = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(12, 8, BufferedImage.TYPE_INT_RGB), "PNG", picture);
    var photo = new MockMultipartFile("photo", "payment.png", "image/png", picture.toByteArray());
    mvc.perform(multipart(customerPath).file(photo).param("kind", "PAYMENT").param("note", "Mã giao dịch TEST")
        .cookie(customer).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(multipart(customerPath).file(photo).param("kind", "PAYMENT").param("note", "Mã giao dịch TEST")
        .cookie(customer).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get("/api/notifications").param("category", "ORDER").cookie(staff))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("DISPUTE_PAYMENT"))
        .andExpect(jsonPath("$.items[0].orderId").value(order.id()))
        .andExpect(jsonPath("$.items[0].read").value(false))
        .andExpect(jsonPath("$.items[?(@.kind == 'DISPUTE_PAYMENT')]").value(org.hamcrest.Matchers.hasSize(1)));
    mvc.perform(get("/api/notifications").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.kind == 'DISPUTE_PAYMENT')]").isEmpty());
    mvc.perform(get(customerPath).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].evidence[0].hasPhoto").value(true));
    db.update("UPDATE shop_order SET payment_expires_at=CURRENT_TIMESTAMP-INTERVAL '1 minute' WHERE id=?", order.id());
    cancellations.expire(order.id());
    mvc.perform(get("/api/orders/" + order.id()).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.disputeStatus").value("PAYMENT"));
    mvc.perform(get(customerPath).cookie(register("dispute-outsider@test.local"))).andExpect(status().isNotFound());
    Long id = db.queryForObject("SELECT id FROM order_dispute WHERE order_id=?", Long.class, order.id());
    mvc.perform(multipart(staffPath + "/" + id + "/evidence").param("note", "Đã tra cứu")
        .cookie(employee).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get("/api/admin/shipper-payroll").cookie(employee)).andExpect(status().isForbidden());
    mvc.perform(get("/api/admin/employees/faults").cookie(employee)).andExpect(status().isForbidden());
    for (var actor : List.of(employee, staff)) {
      mvc.perform(multipart(staffPath + "/" + id + "/decision")
          .param("approve", "false").param("note", "Không tìm thấy tiền vào").cookie(actor).with(csrf()))
          .andExpect(actor == employee ? status().isForbidden() : status().isNoContent());
    }
    mvc.perform(get("/api/orders/" + order.id()).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
  }

  @Test
  @Transactional
  void shipperCanReportEveryPickupFailureWithoutCountingRetriesOrStaleAssignments() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var shipper = register("pickup-failure-shipper@test.local");
    var outsider = register("pickup-failure-outsider@test.local");
    long courier = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='pickup-failure-shipper@test.local' RETURNING id", Long.class);
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='pickup-failure-outsider@test.local'");
    approveTestStaff();
    var staff = admin();
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567",
        "Synthetic pickup address", "COD", List.of(new OrderInput.Line(1, 1))));
    orders.advance(order.id(), "CONFIRMED");
    String orderPath = "/api/admin/orders/" + order.id();
    String task = "/api/shipper/deliveries/" + order.id();
    String assignment = mapper.writeValueAsString(Map.of("shipperId", courier));
    String priorFailure = null;
    for (int attempt = 0; attempt < 2; attempt++) {
      var assigned = mvc.perform(put(orderPath + "/delivery").contentType("application/json").content(assignment)
          .cookie(staff).with(csrf())).andExpect(status().isOk()).andReturn();
      String assignedAt = mapper.readTree(assigned.getResponse().getContentAsString()).path("assignedAt").asText();
      if (priorFailure != null) {
        mvc.perform(post(task + "/failed").contentType("application/json").content(priorFailure)
            .cookie(shipper).with(csrf())).andExpect(status().isBadRequest());
      }
      String failure = mapper.writeValueAsString(Map.of("kind", "SHIPPER_PICKUP_UNABLE", "assignedAt", assignedAt,
          "reason", "Xe không thể tới kho"));
      mvc.perform(post(task + "/failed").contentType("application/json").content(failure)
          .cookie(outsider).with(csrf())).andExpect(status().isNotFound());
      for (int replay = 0; replay < 2; replay++) {
        mvc.perform(post(task + "/failed").contentType("application/json").content(failure)
            .cookie(shipper).with(csrf())).andExpect(status().isOk())
            .andExpect(jsonPath("$.orderStatus").value("CONFIRMED"))
            .andExpect(jsonPath("$.status").value("FAILED"))
            .andExpect(jsonPath("$.failureKind").value("SHIPPER_PICKUP_UNABLE"));
      }
      mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isBadRequest());
      priorFailure = failure;
    }
    mvc.perform(get("/api/orders/" + order.id()).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.deliveryStatus").value("FAILED"));
    assertThat(db.queryForObject("""
        SELECT COUNT(*) FROM order_delivery_event WHERE order_id=? AND action='SHIPPER_PICKUP_UNABLE'
        """, Integer.class, order.id())).isEqualTo(2);
    String shipperReviews = """
        SELECT COUNT(*) FROM order_dispute WHERE order_id=? AND subject_id=? AND fault_role='SHIPPER'
        """;
    assertThat(db.queryForObject(shipperReviews, Integer.class, order.id(), courier)).isZero();

    var assigned = mvc.perform(put(orderPath + "/delivery").contentType("application/json").content(assignment)
        .cookie(staff).with(csrf())).andExpect(status().isOk()).andReturn();
    String assignedAt = mapper.readTree(assigned.getResponse().getContentAsString()).path("assignedAt").asText();
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isOk());
    String beforeStart = mapper.writeValueAsString(Map.of("kind", "SHIPPER_UNABLE", "assignedAt", assignedAt,
        "reason", "Không thể đi giao vào ngày đã hẹn"));
    mvc.perform(post(task + "/failed").contentType("application/json").content(beforeStart)
        .cookie(shipper).with(csrf())).andExpect(status().isBadRequest());
    String retryDate = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
    mvc.perform(post(task + "/failed").contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("kind", "CUSTOMER_RESCHEDULED", "redeliveryDate", retryDate)))
        .cookie(shipper).with(csrf())).andExpect(status().isOk());
    mvc.perform(post(task + "/failed").contentType("application/json")
        .content(beforeStart)
        .cookie(shipper).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
        .andExpect(jsonPath("$.redeliveryDate").value(retryDate));
    assertThat(db.queryForObject(shipperReviews, Integer.class, order.id(), courier)).isEqualTo(1);
    var employee = register("fault-employee@test.local");
    long worker = db.queryForObject("UPDATE app_user SET role='EMPLOYEE' WHERE email='fault-employee@test.local' RETURNING id", Long.class);
    approveTestStaff();
    String disputes = orderPath + "/disputes";
    mvc.perform(multipart(disputes + "/employee-fault").param("employee", "" + worker).param("note", "Kiểm tra soạn hàng")
        .cookie(employee).with(csrf())).andExpect(status().isNoContent());
    String base = "/api/admin/employees/faults";
    mvc.perform(get(base + "/pending").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)));
    long report = db.queryForObject("SELECT id FROM order_dispute WHERE order_id=? AND subject_id=?", Long.class, order.id(), worker);
    long original = db.queryForObject("SELECT id FROM order_dispute WHERE order_id=? AND subject_id=?", Long.class, order.id(), courier);
    for (long id : new long[]{report,original}) {
      mvc.perform(multipart(disputes + "/" + id + "/decision").param("approve","true")
          .param("severity","MAJOR").param("note","Đóng gói sai").cookie(staff).with(csrf()))
          .andExpect(id == report ? status().isNoContent() : status().isBadRequest());
    }
    mvc.perform(get("/api/faults").cookie(employee)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].severity").value("MAJOR"));
    mvc.perform(get("/api/faults").cookie(shipper)).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    String appeal = "/api/faults/" + report + "/appeal";
    String body = mapper.writeValueAsString(Map.of("note", "Kiểm tra lại"));
    mvc.perform(post(appeal).cookie(shipper).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isBadRequest());
    for (int i = 0; i < 2; i++) {
      mvc.perform(post(appeal).cookie(employee).with(csrf()).contentType("application/json").content(body))
          .andExpect(i == 0 ? status().isNoContent() : status().isBadRequest());
    }
    mvc.perform(get(base).param("appeals", "true").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(report));
    mvc.perform(get(base + "/summary").cookie(staff)).andExpect(status().isOk()).andExpect(jsonPath("$[0].major").value(1));
    mvc.perform(post(base + "/" + report + "/REVOKE").cookie(employee).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    for (String action : List.of("UPHOLD","REVOKE"))
      mvc.perform(post(base + "/" + report + "/" + action).cookie(staff).with(csrf()).contentType("application/json").content(body))
          .andExpect(status().isNoContent());
    mvc.perform(get("/api/faults").cookie(employee)).andExpect(status().isOk())
        .andExpect(jsonPath("$.recent").value(0)).andExpect(jsonPath("$.items[0].revokedAt").exists())
        .andExpect(jsonPath("$.items[0].appealResult").exists());
    mvc.perform(get(base + "/summary").cookie(staff)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
  }

  @Test
  @Transactional
  void faultPolicyOnlyCountsActiveDecisions() throws Exception {
    var staff = admin();
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    long manager = db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1", Long.class);
    var items = List.of(new OrderInput.Line(1,1));
    var input = new OrderInput(UUID.randomUUID(), "Sample", "0900000000","Synthetic test address", "COD",items);
    long order = orders.place(owner, input).id();
    long last = 0;
    db.update("UPDATE shop_order SET status='CANCELLED',cancelled_at=now() WHERE id=?", order);
    for (int i = 0; i < 5; i++) {
      last = db.queryForObject("""
          INSERT INTO order_dispute(order_id,kind,subject_id,fault_role,note)
          VALUES (?,'DELIVERY_FAULT',?,'CUSTOMER','Test') RETURNING id
          """, Long.class, order, owner);
      mvc.perform(multipart("/api/admin/orders/" + order + "/disputes/" + last + "/decision")
          .param("approve","true").param("note","Test").cookie(staff).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(get("/api/faults").cookie(customer)).andExpect(status().isOk())
          .andExpect(jsonPath("$.warning").value(i>=2)).andExpect(jsonPath("$.codBlocked").value(i>=4));
    }
    mvc.perform(get("/api/notifications").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("FAULT_COD")).andExpect(jsonPath("$.items[2].kind").value("FAULT_WARNING"));
    mvc.perform(get("/api/payment-options").cookie(customer)).andExpect(status().isOk()).andExpect(jsonPath("$.codBlocked").value(true));
    assertThat(orders.place(owner, input).id()).isEqualTo(order);
    String quote = mapper.writeValueAsString(new OrderInput.QuoteRequest(items, null, "HCM", null));
    mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf()).contentType("application/json").content(quote))
        .andExpect(status().isBadRequest());
    var fresh = new OrderInput(UUID.randomUUID(), "Sample", "0900000000","Synthetic test address", null,items);
    mvc.perform(post("/api/orders").cookie(customer).with(csrf()).contentType("application/json").content(mapper.writeValueAsString(fresh)))
        .andExpect(status().isBadRequest());
    mvc.perform(post("/api/orders/quote").cookie(customer).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(new OrderInput.QuoteRequest(items, "SEPAY", "HCM", null)))).andExpect(status().isOk());
    db.update("UPDATE order_fault SET created_at=now()-interval '720 hours' WHERE dispute_id=?",last);
    mvc.perform(get("/api/payment-options").cookie(customer)).andExpect(status().isOk()).andExpect(jsonPath("$.codBlocked").value(false));
    db.update("UPDATE order_fault SET created_at=now() WHERE dispute_id=?",last);
    mvc.perform(post("/api/admin/employees/faults/" + last + "/REVOKE").cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("note","Sai đối tượng")))).andExpect(status().isNoContent());
    assertThat(orders.place(owner,fresh).id()).isNotEqualTo(order);

    register("bonus@test.local");
    long courier = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='bonus@test.local' RETURNING id",Long.class);
    String month = java.time.YearMonth.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusMonths(1).toString();
    var saved = payroll.save(courier,month,1000000,10000,0,100000L,null);
    assertThat(saved.totalPay()).isEqualTo(1100000);
    for (String severity : List.of("MINOR","MAJOR","CRITICAL")) {
      long id = db.queryForObject("""
          INSERT INTO order_dispute(order_id,kind,subject_id,fault_role,note,state)
          VALUES (?,'DELIVERY_FAULT',?,'SHIPPER','Test','APPROVED') RETURNING id
          """,Long.class,order,courier);
      db.update("""
          INSERT INTO order_fault(dispute_id,user_id,role,recorded_by,severity,created_at)
          VALUES (?,?,'SHIPPER',?,?,now()-interval '1 month')
          """,id,courier,manager,severity);
      if ("CRITICAL".equals(severity)) {
        assertThat(payroll.mine(courier,month).qualityBonus()).isZero();
        db.update("UPDATE order_fault SET revoked_at=now() WHERE dispute_id=?",id);
      }
    }
    assertThat(payroll.mine(courier,month).qualityBonus()).isEqualTo(60000);
    mvc.perform(post("/api/admin/shipper-payroll/" + courier + "/paid").param("month",month).cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("deliveryCount",0,"revision",saved.revision(),
            "reductionPercent",0,"faultCount",0)))).andExpect(status().isConflict());
    var paid = payroll.markPaid(courier,month,0,saved.revision(),manager,40,2L,null,null);
    db.update("UPDATE order_fault SET revoked_at=now() WHERE user_id=?",courier);
    assertThat(payroll.mine(courier,month)).isEqualTo(paid);
    assertThat(paid.totalPay()).isEqualTo(1060000);
  }

  @Test
  @Transactional
  void approvedNonReceiptKeepsDeliveryEvidenceAndAllowsReassignment() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var previousShipper=register("nonreceipt-shipper@test.local");
    register("replacement-shipper@test.local");
    long courier = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='nonreceipt-shipper@test.local' RETURNING id", Long.class);
    long replacement = db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='replacement-shipper@test.local' RETURNING id", Long.class);
    approveTestStaff();
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Customer", "0901234567",
        "Test non-receipt address", "SEPAY", List.of(new OrderInput.Line(1, 1))));
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
    db.update("""
        INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,completed_at,completion_key)
        VALUES(?,?,?,'DELIVERED',CURRENT_TIMESTAMP,?)
        """, order.id(), courier, adminId, UUID.randomUUID().toString());
    db.update("INSERT INTO order_delivery_photo(order_id,content) VALUES(?,?)", order.id(), new byte[]{1});
    String path = "/api/orders/" + order.id() + "/disputes";
    mvc.perform(multipart(path).param("kind", "NOT_RECEIVED").param("note", "Kiểm tra lần giao")
        .cookie(customer).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get("/api/notifications").cookie(admin())).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("DISPUTE_NOT_RECEIVED"));
    Long id = db.queryForObject("SELECT id FROM order_dispute WHERE order_id=?", Long.class, order.id());
    Long proof = db.queryForObject("SELECT id FROM order_dispute_evidence WHERE dispute_id=? AND source='DELIVERY'", Long.class, id);
    mvc.perform(get(path + "/" + id + "/evidence/" + proof).cookie(customer)).andExpect(status().isNotFound());
    String staffPath = "/api/admin/orders/" + order.id();
    var admin = admin();
    register("advice@test.local");
    long worker = db.queryForObject("UPDATE app_user SET role='EMPLOYEE' WHERE email='advice@test.local' RETURNING id", Long.class);
    mvc.perform(multipart(staffPath + "/disputes/employee-fault").param("employee", "" + worker).param("cause","ADVICE")
        .param("note", "Tư vấn nhầm").cookie(admin).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(multipart(staffPath + "/disputes/" + id + "/decision")
        .param("approve", "true").param("note", "Đã đối chiếu").cookie(admin).with(csrf())).andExpect(status().isNoContent());
    assertThat(db.queryForObject("SELECT user_id FROM order_fault WHERE dispute_id=?", Long.class, id)).isEqualTo(courier);
    mvc.perform(get(staffPath + "/disputes/" + id + "/evidence/" + proof).cookie(admin)).andExpect(status().isOk());
    mvc.perform(put(staffPath + "/delivery").contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", replacement))).cookie(admin).with(csrf()))
        .andExpect(status().isBadRequest());
    for (String step:List.of("RETURN","RETURNED","RECEIVE")) {
      boolean courierStep=step.equals("RETURNED");
      mvc.perform(multipart("/api/"+(courierStep?"shipper":"admin")+"/parcels/"+order.id())
          .param("revision",db.queryForObject("SELECT parcel_revision::text FROM order_delivery WHERE order_id=?",String.class,order.id()))
          .param("action",step).param("note","Đối chiếu trả kho")
          .cookie(courierStep?previousShipper:admin).with(csrf())).andExpect(status().isNoContent());
    }
    mvc.perform(put(staffPath + "/delivery").contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("shipperId", replacement))).cookie(admin).with(csrf()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.shipperId").value(replacement));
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
    approveTestStaff();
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
    String detail = "/api/orders/" + id + "/delivery";
    mvc.perform(get(detail).cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.orderId").value(id))
        .andExpect(jsonPath("$.items[0].quantity").value(2));
    mvc.perform(get(detail).cookie(other)).andExpect(status().isNotFound());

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
    assertThat(db.queryForObject("SELECT count(*) FROM order_dispute WHERE order_id=? AND fault_role='SHIPPER'",
        Integer.class, id)).isZero();
    mvc.perform(get("/api/admin/orders").param("actionStatus", "REASSIGNMENT").cookie(admin))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].actionStatus").value("REASSIGNMENT"));
    mvc.perform(get("/api/notifications").cookie(admin)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("DELIVERY_REASSIGN"));
    String warehouse="/api/admin/parcels/"+id;
    String parcel="/api/shipper/parcels/"+id;
    java.util.function.Supplier<String> rev=()->db.queryForObject(
        "SELECT parcel_revision::text FROM order_delivery WHERE order_id=?",String.class,id);
    String replacement=mapper.writeValueAsString(Map.of("shipperId",otherId));
    mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
        .content(replacement)).andExpect(status().isBadRequest());
    if (guest) {
      mvc.perform(multipart(warehouse).param("action","TRANSFER").param("revision",rev.get())
          .param("target",""+otherId).param("note","Điểm hẹn").cookie(admin).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(get("/api/shipper/parcels").cookie(other)).andExpect(status().isOk())
          .andExpect(jsonPath("$[0].orderId").value(id));
      mvc.perform(multipart(warehouse).param("action","APPROVE").param("revision",rev.get())
          .param("note","Duyệt").cookie(admin).with(csrf())).andExpect(status().isBadRequest());
      var picture=new java.io.ByteArrayOutputStream();
      javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(100,100,1),"png",picture);
      mvc.perform(multipart(parcel).file(new MockMultipartFile("photo","test.png","image/png",picture.toByteArray()))
          .param("action","RELEASE").param("revision",rev.get()).cookie(shipper).with(csrf()))
          .andExpect(status().isBadRequest());
      String meetingAt=OffsetDateTime.now().plusHours(2).toString();
      mvc.perform(multipart(parcel).param("action","PROPOSE_MEETING").param("revision",rev.get())
          .param("location","Điểm hẹn thử nghiệm").param("meetingAt",meetingAt).cookie(other).with(csrf()))
          .andExpect(status().isNotFound());
      mvc.perform(multipart(warehouse).param("action","PROPOSE_MEETING").param("revision",rev.get())
          .param("location","Điểm hẹn thử nghiệm").param("meetingAt",meetingAt).cookie(admin).with(csrf()))
          .andExpect(status().isForbidden());
      mvc.perform(multipart(parcel).param("action","PROPOSE_MEETING").param("revision",rev.get())
          .param("location","Điểm hẹn thử nghiệm").param("meetingAt",OffsetDateTime.now().minusHours(1).toString())
          .cookie(shipper).with(csrf())).andExpect(status().isBadRequest());
      mvc.perform(multipart(parcel).param("action","PROPOSE_MEETING").param("revision",rev.get())
          .param("location","Điểm hẹn thử nghiệm").param("meetingAt",meetingAt).cookie(shipper).with(csrf()))
          .andExpect(status().isNoContent());
      mvc.perform(get(parcel+"/meeting").cookie(customer)).andExpect(status().isForbidden());
      mvc.perform(get(warehouse+"/meeting").cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.location").value("Điểm hẹn thử nghiệm"));
      mvc.perform(get("/api/shipper/parcels").cookie(other)).andExpect(status().isOk())
          .andExpect(jsonPath("$[0].meeting.location").value("Điểm hẹn thử nghiệm"));
      mvc.perform(multipart(parcel).param("action","CONFIRM_MEETING").param("revision",rev.get())
          .cookie(shipper).with(csrf())).andExpect(status().isNotFound());
      mvc.perform(multipart(parcel).param("action","CHANGE_MEETING").param("revision",rev.get())
          .param("note","Xin đổi sang cổng B").cookie(other).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(multipart(parcel).param("action","CONFIRM_MEETING").param("revision",rev.get())
          .cookie(other).with(csrf())).andExpect(status().isBadRequest());
      mvc.perform(multipart(parcel).param("action","PROPOSE_MEETING").param("revision",rev.get())
          .param("location","Cổng B thử nghiệm").param("meetingAt",meetingAt).cookie(shipper).with(csrf()))
          .andExpect(status().isNoContent());
      String confirmedRevision=rev.get();
      for(int repeat=0;repeat<2;repeat++) {
        mvc.perform(multipart(parcel).param("action","CONFIRM_MEETING").param("revision",confirmedRevision)
            .cookie(other).with(csrf())).andExpect(status().isNoContent());
      }
      String staleRevision=rev.get();
      mvc.perform(multipart(parcel).param("action","PROPOSE_MEETING").param("revision",staleRevision)
          .param("location","Cổng C thử nghiệm").param("meetingAt",meetingAt).cookie(shipper).with(csrf()))
          .andExpect(status().isNoContent());
      mvc.perform(multipart(parcel).param("action","CONFIRM_MEETING").param("revision",staleRevision)
          .cookie(other).with(csrf())).andExpect(status().isBadRequest());
      mvc.perform(get(parcel+"/meeting").cookie(other)).andExpect(status().isOk())
          .andExpect(jsonPath("$.confirmed").value(false));
      mvc.perform(multipart(parcel).file(new MockMultipartFile("photo","test.png","image/png",picture.toByteArray()))
          .param("action","RELEASE").param("revision",rev.get()).cookie(shipper).with(csrf()))
          .andExpect(status().isBadRequest());
      mvc.perform(multipart(parcel).param("action","CONFIRM_MEETING").param("revision",rev.get())
          .cookie(other).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(multipart(parcel).file(new MockMultipartFile("photo","test.png","image/png",picture.toByteArray()))
          .param("action","RELEASE").param("revision",rev.get()).cookie(shipper).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(multipart(parcel).param("action","CHANGE_MEETING").param("revision",rev.get())
          .param("note","Không được đổi sau bàn giao").cookie(other).with(csrf())).andExpect(status().isBadRequest());
      mvc.perform(multipart(parcel).param("action","ACCEPT").param("revision",rev.get())
          .cookie(shipper).with(csrf())).andExpect(status().isNotFound());
      mvc.perform(multipart(parcel).param("action","ACCEPT").param("revision",rev.get())
          .cookie(other).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(multipart(warehouse).param("action","APPROVE").param("revision",rev.get())
          .param("note","Đã kiểm tra").cookie(admin).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(get(warehouse+"/meeting").cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.location").doesNotExist()).andExpect(jsonPath("$.confirmed").value(false));
    } else {
      mvc.perform(multipart(warehouse).param("action","RETURN").param("revision",rev.get())
          .param("note","Trả kho").cookie(admin).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(multipart(parcel).param("action","RETURNED").param("revision",rev.get())
          .cookie(shipper).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
          .content(replacement)).andExpect(status().isBadRequest());
      mvc.perform(multipart(warehouse).param("action","RECEIVE").param("revision",rev.get())
          .param("note","Đủ hàng").cookie(admin).with(csrf())).andExpect(status().isNoContent());
      mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
          .content(replacement)).andExpect(status().isOk());
      mvc.perform(get("/api/notifications").cookie(other)).andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].kind").value("DELIVERY_ASSIGNED"));
    }
    mvc.perform(get("/api/admin/orders").param("actionStatus","REASSIGNMENT").cookie(admin))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/notifications").cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get(orderPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.deliveryReassigned").value(true));
    mvc.perform(post(task + "/start").cookie(shipper).with(csrf())).andExpect(status().isNotFound());
    mvc.perform(post(task + "/start").cookie(other).with(csrf())).andExpect(status().isOk());
    for (int attempt = 1; attempt <= 3; attempt++) {
      for (int replay = 0; replay < 2; replay++) {
        mvc.perform(post(task + "/failed").cookie(other).with(csrf()).contentType("application/json")
            .content("{\"kind\":\"CUSTOMER_UNREACHABLE\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.orderStatus").value("SHIPPING"));
      }
      mvc.perform(get("/api/notifications").cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].kind").value("DELIVERY_UNREACHABLE"))
          .andExpect(jsonPath("$.items[?(@.kind == 'DELIVERY_UNREACHABLE')]").value(org.hamcrest.Matchers.hasSize(attempt)));
      if (attempt < 3) {
        mvc.perform(put(assignment).cookie(admin).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(Map.of("shipperId", otherId)))).andExpect(status().isOk());
        mvc.perform(post(task + "/start").cookie(other).with(csrf())).andExpect(status().isOk());
      }
    }
    Long dispute = db.queryForObject("""
        SELECT id FROM order_dispute WHERE order_id=? AND fault_role='CUSTOMER' AND state='OPEN'
        """, Long.class, id);
    mvc.perform(multipart("/api/admin/orders/" + id + "/disputes/" + dispute + "/decision")
        .param("approve", "true").param("note", "Đã kiểm tra ba lần giao").cookie(admin).with(csrf()))
        .andExpect(status().isNoContent());
    mvc.perform(get(orderPath).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.cancellationReason").value("CUSTOMER_UNREACHABLE"))
        .andExpect(jsonPath("$.stockReturnStatus").value("RETURN_IN_TRANSIT"))
        .andExpect(jsonPath("$.refundStatus").doesNotExist());
    String ownerInbox = guest ? orderPath + "/notifications" : "/api/notifications";
    mvc.perform(get(ownerInbox).cookie(receipt)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("ORDER_CANCELLED"));
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(28);
    String returned = "/api/shipper/parcels/" + id;
    String custody = "SELECT custody FROM order_delivery WHERE order_id=?";
    assertThat(db.queryForObject(custody, String.class, id)).isEqualTo("RETURN_REQUESTED");
    mvc.perform(get("/api/notifications").cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].kind").value("PARCEL_RETURN"));
    mvc.perform(get(returned).cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.instruction").value("Đơn đã hủy. Vui lòng trả hàng về kho."));
    // Admin can still receive the parcel when the holder has not confirmed (guest case).
    if (!guest) {
      long revision = db.queryForObject("SELECT parcel_revision FROM order_delivery WHERE order_id=?", Long.class, id);
      mvc.perform(multipart(returned).param("action","RETURNED").param("revision",Long.toString(revision))
          .cookie(shipper).with(csrf())).andExpect(status().isNotFound());
      mvc.perform(multipart("/api/admin/parcels/" + id).param("action","LOST").param("revision",Long.toString(revision))
          .param("note","Test").cookie(admin).with(csrf())).andExpect(status().isBadRequest());
      for (int replay = 0; replay < 2; replay++) {
        mvc.perform(multipart(returned).param("action","RETURNED").param("revision",Long.toString(revision))
            .cookie(other).with(csrf())).andExpect(status().isNoContent());
      }
      assertThat(db.queryForObject(custody, String.class, id)).isEqualTo("RETURN_PENDING");
      mvc.perform(get("/api/notifications").cookie(admin)).andExpect(status().isOk())
          .andExpect(jsonPath("$.items[0].kind").value("PARCEL_RETURNED"));
      assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(28);
    }
    String stockReturn = "/api/admin/orders/" + id + "/stock-return";
    mvc.perform(post(stockReturn).cookie(customer).with(csrf()).contentType("application/json")
        .content("{\"resellable\":true}")).andExpect(status().isForbidden());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(stockReturn).cookie(admin).with(csrf()).contentType("application/json")
          .content("{\"resellable\":true}")).andExpect(status().isOk())
          .andExpect(jsonPath("$.stockReturnStatus").value("RETURN_RECEIVED"));
    }
    assertThat(db.queryForObject(custody, String.class, id)).isEqualTo("AT_WAREHOUSE");
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
    assertThat(db.queryForObject("SELECT COUNT(*) FROM order_delivery_event WHERE order_id=? AND action='CUSTOMER_UNREACHABLE'",
        Integer.class, id)).isEqualTo(3);
    assertThat(db.queryForObject("SELECT COUNT(*) FROM order_fault WHERE dispute_id=?",
        Integer.class, dispute)).isEqualTo(1);
  }

  @Test
  @Transactional
  void employeePaymentNotifiesOnlyTheRecipientOnce() throws Exception {
    var employee = register("salary@test.local");
    var colleague = register("colleague@test.local");
    var manager = admin();
    db.update("UPDATE app_user SET role='EMPLOYEE' WHERE email IN ('salary@test.local','colleague@test.local')");
    approveTestStaff();
    long id = db.queryForObject("SELECT id FROM app_user WHERE email='salary@test.local'", Long.class);
    String month = "2024-05";
    String inbox = "/api/notifications";
    var saved = payroll.save(id, month, 1000000, 0, 0);
    var payment = mapper.writeValueAsBytes(Map.of("deliveryCount", 0, "revision", saved.revision(),
        "fingerprint", saved.fingerprint()));
    String path = "/api/admin/shipper-payroll/" + id + "/paid";
    mvc.perform(post(path).param("month", month).cookie(manager).with(csrf())
        .contentType("application/json").content(payment)).andExpect(status().isBadRequest());
    mvc.perform(get(inbox).cookie(employee)).andExpect(status().isOk())
        .andExpect(jsonPath("$.unreadByCategory.PAYROLL").value(0));
    var picture = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(12, 8, BufferedImage.TYPE_INT_RGB), "PNG", picture);
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(multipart(path).file(new MockMultipartFile("payment", "", "application/json", payment))
          .file(new MockMultipartFile("proof", "proof.png", "image/png", picture.toByteArray()))
          .param("month", month).cookie(manager).with(csrf())).andExpect(status().isOk());
    }
    mvc.perform(get("/api/staff/me/payroll").param("month", month).cookie(employee))
        .andExpect(status().isOk()).andExpect(jsonPath("$.paidAt").isString());
    var result = mvc.perform(get(inbox).param("category", "PAYROLL").cookie(employee))
        .andExpect(status().isOk()).andExpect(jsonPath("$.unreadByCategory.PAYROLL").value(1))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].kind").value("PAYROLL_PAID"))
        .andExpect(jsonPath("$.items[0].orderId").doesNotExist())
        .andExpect(jsonPath("$.items[0].payrollMonth").value(month)).andReturn();
    long event = mapper.readTree(result.getResponse().getContentAsByteArray()).at("/items/0/id").asLong();
    String read = inbox + "/" + event + "/read";
    for (var other : List.of(colleague, manager, customer)) {
      mvc.perform(get(inbox).param("category", "PAYROLL").cookie(other))
          .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
      mvc.perform(post(read).cookie(other).with(csrf())).andExpect(status().isNotFound());
    }
    mvc.perform(post(read).cookie(employee).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get(inbox).cookie(employee)).andExpect(jsonPath("$.unreadByCategory.PAYROLL").value(0));
  }

  @Test
  @Transactional
  void shipperPayrollCountsVietnamMonthAndLocksPaidAmounts() throws Exception {
    var shipper = register("payroll-shipper@test.local");
    var other = register("payroll-other@test.local");
    var staff = admin();
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email LIKE 'payroll-%@test.local'");
    approveTestStaff();
    long shipperId = db.queryForObject("SELECT id FROM app_user WHERE email='payroll-shipper@test.local'", Long.class);
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    long customerId = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    for (String timestamp : List.of("2024-04-30T16:59:59Z", "2024-04-30T17:00:00Z", "2024-05-31T17:00:00Z")) {
      long id = db.queryForObject("""
          INSERT INTO shop_order(user_id,request_key,recipient,phone,address,total,status)
          VALUES (?,?,'Test','0000000000','Test',1000,'DELIVERED') RETURNING id
          """, Long.class, customerId, UUID.randomUUID().toString());
      db.update("""
          INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,completed_at,completion_key)
          VALUES (?,?,?,'DELIVERED',?,?)
          """, id, shipperId, adminId, OffsetDateTime.parse(timestamp), UUID.randomUUID().toString());
    }
    String list = "/api/admin/shipper-payroll";
    String path = list + "/" + shipperId;
    String mine = "/api/shipper/payroll";
    String month = "2024-05";
    String rates = "{\"basePay\":1000000,\"perDeliveryPay\":15000,\"revision\":0}";
    String payment = "{\"deliveryCount\":1,\"revision\":1}";
    mvc.perform(get(list).param("month", month).cookie(shipper)).andExpect(status().isForbidden());
    mvc.perform(get(mine).param("month", month).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get(list).param("month", month).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].deliveryCount").value(1)).andExpect(jsonPath("$[0].revision").value(0));
    mvc.perform(get(mine).param("month", month).cookie(other)).andExpect(status().isOk())
        .andExpect(jsonPath("$.deliveryCount").value(0)).andExpect(jsonPath("$.revision").value(0));
    mvc.perform(put(path).param("month", month).cookie(staff).with(csrf())
        .contentType("application/json").content(rates.replace("15000", "15000.5"))).andExpect(status().isBadRequest());
    mvc.perform(put(path).param("month", month).cookie(staff).with(csrf())
        .contentType("application/json").content(rates)).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalPay").value(1015000)).andExpect(jsonPath("$.revision").value(1));
    mvc.perform(put(path).param("month", month).cookie(staff).with(csrf())
        .contentType("application/json").content(rates.replace("15000", "16000"))).andExpect(status().isConflict());
    mvc.perform(post(path + "/paid").param("month", month).cookie(staff).with(csrf())
        .contentType("application/json").content(payment.replace("Count\":1", "Count\":2")))
        .andExpect(status().isConflict());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(path + "/paid").param("month", month).cookie(staff).with(csrf())
          .contentType("application/json").content(payment)).andExpect(status().isOk())
          .andExpect(jsonPath("$.paidAt").isString()).andExpect(jsonPath("$.revision").value(2));
    }
    mvc.perform(put(path).param("month", month).cookie(staff).with(csrf())
        .contentType("application/json").content(rates.replace("revision\":0", "revision\":2")))
        .andExpect(status().isConflict());
    mvc.perform(get(mine).param("month", month).cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.totalPay").value(1015000)).andExpect(jsonPath("$.paidAt").isString());
    mvc.perform(get("/api/notifications").param("category", "PAYROLL").cookie(shipper))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].payrollMonth").value(month));
  }

  @Test
  void parcelAlertsEscalateOnceAndDoNotTransferCustody() throws Exception {
    var shipper=register("parcel-time@test.local");
    long holder=db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='parcel-time@test.local' RETURNING id",Long.class);
    approveTestStaff();
    long owner=db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'",Long.class);
    long manager=db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1",Long.class);
    long id=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000",
        "Synthetic delivery address","COD",List.of(new OrderInput.Line(1,1)),"HCM",null,null,null)).id();
    long next=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000",
        "Synthetic delivery address","COD",List.of(new OrderInput.Line(1,1)),"HCM",null,null,null)).id();
    db.update("UPDATE shop_order SET status='SHIPPING',created_at=now()-interval '10 days' WHERE id=?",id);
    db.update("""
        INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,custody,started_at)
        VALUES(?,?,?,'OUT_FOR_DELIVERY','WITH_SHIPPER',now()-interval '3 days')
        """,id,holder,manager);
    parcels.alerts();
    parcels.alerts();
    assertThat(db.queryForObject("SELECT count(*) FROM order_notification WHERE order_id=? AND kind='PARCEL_ALERT_4'",Integer.class,id)).isEqualTo(2);
    assertThat(db.queryForObject("SELECT count(*) FROM order_dispute WHERE order_id=? AND state='OPEN'",Integer.class,id)).isOne();
    String candidates="/api/admin/orders/"+next+"/delivery/candidates";
    mvc.perform(get(candidates).cookie(admin()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.shippers").isEmpty());
    mvc.perform(multipart("/api/shipper/parcels/"+id).param("action","EXPLAIN").param("revision","0")
        .param("note","Kẹt xe").cookie(shipper).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get(candidates).cookie(admin()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.shippers[0].id").value(holder));
    mvc.perform(multipart("/api/admin/parcels/"+id).param("action","EXTEND").param("revision","1")
        .param("minutes","60").param("note","Đã kiểm tra").cookie(admin()).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(get("/api/orders/"+id+"/delivery").cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.custody").value("WITH_SHIPPER")).andExpect(jsonPath("$.alertStage").value(2));
    mvc.perform(multipart("/api/admin/parcels/"+id).param("action","RETURN").param("revision","2")
        .param("note","Trả về kho").cookie(admin()).with(csrf())).andExpect(status().isNoContent());
    mvc.perform(post("/api/shipper/deliveries/"+id+"/failed").cookie(shipper).with(csrf())
        .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
  }

  @Test
  @Transactional
  void shipperDeadlineIsEndOfExpectedDeliveryDayInEveryZone() throws Exception {
    register("parcel-deadline@test.local");
    long holder=db.queryForObject("UPDATE app_user SET role='SHIPPER' WHERE email='parcel-deadline@test.local' RETURNING id",Long.class);
    long owner=db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'",Long.class);
    long manager=db.queryForObject("SELECT id FROM app_user WHERE role='ADMIN' LIMIT 1",Long.class);
    var zone=java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    var due="SELECT (due AT TIME ZONE 'Asia/Ho_Chi_Minh')::text FROM parcel_clock WHERE order_id=?";
    for (var area:Map.of("HCM",2,"OTHER",5).entrySet()) {
      long id=orders.place(owner,new OrderInput(UUID.randomUUID(),"Sample","0900000000",
          "Synthetic delivery address","COD",List.of(new OrderInput.Line(1,1)),area.getKey(),null,null,null)).id();
      var placed=java.time.LocalDate.of(2026,3,10);
      db.update("UPDATE shop_order SET status='SHIPPING',created_at=? WHERE id=?",placed.atTime(9,0).atZone(zone).toOffsetDateTime(),id);
      db.update("""
          INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,custody,started_at)
          VALUES(?,?,?,'OUT_FOR_DELIVERY','WITH_SHIPPER',?)
          """,id,holder,manager,placed.plusDays(1).atTime(8,0).atZone(zone).toOffsetDateTime());
      var promised=placed.plusDays(area.getValue());
      assertThat(db.queryForObject(due,String.class,id)).isEqualTo(promised.plusDays(1)+" 00:00:00");
      db.update("UPDATE moc_delivery_promise SET revised_eta=?,revision_reason='Synthetic' WHERE order_id=?",promised.plusDays(1),id);
      assertThat(db.queryForObject(due,String.class,id)).isEqualTo(promised.plusDays(2)+" 00:00:00");
      db.update("UPDATE order_delivery SET redelivery_date=? WHERE order_id=?",promised.plusDays(3),id);
      assertThat(db.queryForObject(due,String.class,id)).isEqualTo(promised.plusDays(4)+" 00:00:00");
      // 23:30 in Vietnam is still the previous UTC day.
      db.update("UPDATE order_delivery SET started_at=? WHERE order_id=?",
          promised.plusDays(6).atTime(23,30).atZone(zone).toOffsetDateTime(),id);
      assertThat(db.queryForObject(due,String.class,id)).isEqualTo(promised.plusDays(7)+" 00:00:00");
    }
  }

  @Test
  void deliveryCompletionNotifiesAdminWhileShipperOnlyReceivesAssignment() throws Exception {
    var shipper = register("inbox-shipper@test.local");
    var staff = admin();
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='inbox-shipper@test.local'");
    approveTestStaff();
    long shipperId = db.queryForObject("SELECT id FROM app_user WHERE email='inbox-shipper@test.local'", Long.class);
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    String adminOrder = "/api/admin/orders/" + order.id();
    String delivery = "/api/shipper/deliveries/" + order.id();
    String inbox = "/api/notifications";

    mvc.perform(get("/api/admin/orders").param("actionStatus", "STORE_PROCESSING").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(order.id()));
    mvc.perform(patch(adminOrder).cookie(staff).with(csrf())
        .contentType("application/json").content("{\"status\":\"CONFIRMED\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.actionStatus").doesNotExist());
    mvc.perform(put(adminOrder + "/delivery").cookie(staff).with(csrf())
        .contentType("application/json").content(mapper.writeValueAsString(Map.of("shipperId", shipperId))))
        .andExpect(status().isOk());
    mvc.perform(post(delivery + "/start").cookie(shipper).with(csrf())).andExpect(status().isOk());
    var picture = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(12, 8, BufferedImage.TYPE_INT_RGB), "PNG", picture);
    var photo = new MockMultipartFile("photo", "handoff.png", "image/png", picture.toByteArray());
    String completionKey = UUID.randomUUID().toString();
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(multipart(delivery + "/complete").file(photo)
          .param("requestKey", completionKey).param("codCollected", Long.toString(order.total()))
          .cookie(shipper).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELIVERED"));
    }
    mvc.perform(get(inbox).param("category", "ORDER").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.contains(
            "ORDER_DELIVERED", "ORDER_SHIPPING", "DELIVERY_ASSIGNED", "ORDER_CONFIRMED", "ORDER_PLACED")));
    mvc.perform(get(inbox).cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.contains("DELIVERY_ASSIGNED")));
    mvc.perform(get(inbox).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].kind", org.hamcrest.Matchers.contains(
            "ORDER_DELIVERED", "ORDER_SHIPPING", "DELIVERY_ASSIGNED", "ORDER_CONFIRMED")));
  }

  @Test
  @Transactional
  void codDefaultPolicyIsEditableOnlyByAdmin() throws Exception {
    var staff = admin();
    var shipper = register("default-cod@test.local");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='default-cod@test.local'");
    approveTestStaff();
    String path = "/api/admin/cod-limits";
    String body = """
        {"limitAmount":3500000,"limitHours":18,"remindHours":8,"warnHours":14,
         "warnAmount":2000000,"escalateHours":36,"reviewHours":3,"discrepancyHours":12}
        """;
    mvc.perform(put(path).cookie(shipper).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(put(path).cookie(staff).with(csrf()).contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(jsonPath("$.defaults.limitHours").value(18));
    mvc.perform(get("/api/shipper/cod-limits").cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.policy.limitAmount").value(3500000))
        .andExpect(jsonPath("$.policy.reviewHours").value(3));
  }

  @Test
  void codLimitsProtectAssignmentAndPickupAndPauseForVerification() throws Exception {
    var shipper = register("limits@test.local");
    var employee = register("limits-staff@test.local");
    var staff = admin();
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='limits@test.local'");
    db.update("UPDATE app_user SET role='EMPLOYEE' WHERE email='limits-staff@test.local'");
    approveTestStaff();
    long id = db.queryForObject("SELECT id FROM app_user WHERE email='limits@test.local'", Long.class);
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    String policy = "/api/admin/cod-limits";
    String mine = "/api/shipper/cod-limits";
    mvc.perform(get(policy).cookie(employee)).andExpect(status().isForbidden());
    mvc.perform(get(policy).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.defaults.limitAmount").value(5000000))
        .andExpect(jsonPath("$.defaults.limitHours").value(24));
    String settings = """
        {"limitAmount":6000000,"limitHours":30,"remindHours":12,"warnHours":20,
         "warnAmount":3000000,"escalateHours":48,"reviewHours":4,"discrepancyHours":24}
        """;
    mvc.perform(put(policy).cookie(employee).with(csrf()).contentType("application/json").content(settings))
        .andExpect(status().isForbidden());
    mvc.perform(put(policy).cookie(staff).with(csrf()).contentType("application/json")
        .content(settings.replace("6000000","0"))).andExpect(status().isBadRequest());
    List<Long> ids = new ArrayList<>();
    for (String method : List.of("COD","COD","COD","COD","SEPAY")) {
      var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", method, List.of(new OrderInput.Line(1, 1))));
      ids.add(order.id());
      db.update("UPDATE shop_order SET status='CONFIRMED' WHERE id=?", order.id());
    }
    String assign = "{\"shipperId\":" + id + "}";
    String start = "/api/shipper/deliveries/" + ids.get(2) + "/start";
    String next = "/api/admin/orders/" + ids.get(3) + "/delivery";
    mvc.perform(put("/api/admin/orders/" + ids.get(2) + "/delivery").cookie(staff).with(csrf())
        .contentType("application/json").content(assign)).andExpect(status().isOk());
    for (long delivered : ids.subList(0,2)) {
      db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=now() WHERE id=?", delivered);
      db.update("UPDATE order_payment SET status='PAID',paid_at=now() WHERE order_id=?", delivered);
      db.update("""
          INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,completed_at,completion_key,cod_collected)
          VALUES (?,?,?,'DELIVERED',now(),?,2500000)
          """, delivered,id,adminId,UUID.randomUUID().toString());
    }
    mvc.perform(get(mine).cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.amountBlocked").value(true)).andExpect(jsonPath("$.timeBlocked").value(false));
    mvc.perform(get(next+"/candidates").cookie(employee)).andExpect(status().isOk())
        .andExpect(jsonPath("$.shippers[0].codBlocked").value(true));
    mvc.perform(put(next).cookie(employee).with(csrf()).contentType("application/json").content(assign))
        .andExpect(status().isConflict());
    mvc.perform(post(start).cookie(shipper).with(csrf())).andExpect(status().isConflict());
    db.update("UPDATE order_payment SET status='PAID',paid_at=now() WHERE order_id=?", ids.get(4));
    mvc.perform(put("/api/admin/orders/"+ids.get(4)+"/delivery").cookie(staff).with(csrf())
        .contentType("application/json").content(assign)).andExpect(status().isOk());
    mvc.perform(post("/api/shipper/deliveries/"+ids.get(4)+"/start").cookie(shipper).with(csrf()))
        .andExpect(status().isOk());
    mvc.perform(put(policy+"?shipperId="+id).cookie(staff).with(csrf()).contentType("application/json")
        .content(settings)).andExpect(status().isOk());
    assertThat(codLimits.read(id).amountBlocked()).isFalse();
    db.update("UPDATE order_delivery SET completed_at=now()-interval '24 hours' WHERE order_id=?", ids.get(0));
    assertThat(codLimits.read(id).timeBlocked()).isFalse();
    mvc.perform(delete(policy+"/"+id).cookie(staff).with(csrf())).andExpect(status().isOk());
    assertThat(codLimits.read(id).timeBlocked()).isTrue();
    codLimits.alert();
    codLimits.alert();
    assertThat(db.queryForObject("SELECT count(*) FROM order_notification WHERE kind='COD_LIMIT_LATE'",
        Integer.class)).isEqualTo(2);
    mvc.perform(get("/api/notifications").cookie(shipper)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.kind=='COD_LIMIT_LATE')]").isNotEmpty());
    long first = ids.get(0);
    long review = db.queryForObject("SELECT id FROM order_dispute WHERE incident=? AND state='OPEN' AND subject_id=?",
        Long.class, "cod24-"+first,id);
    db.update("UPDATE order_delivery SET completed_at=now()-interval '49 hours' WHERE order_id=?",first);
    codLimits.alert();
    codLimits.alert();
    assertThat(db.queryForObject("SELECT id FROM order_dispute WHERE incident=? AND state='OPEN'",
        Long.class,"cod48-"+first)).isEqualTo(review);
    assertThat(db.queryForObject("SELECT count(*) FROM order_fault WHERE dispute_id=?",Integer.class,review)).isZero();
    mvc.perform(multipart("/api/admin/orders/" + first + "/disputes/" + review + "/decision")
        .param("approve","true").param("severity","MINOR").param("note","Synthetic COD review")
        .cookie(staff).with(csrf())).andExpect(status().isNoContent());
    codLimits.alert();
    assertThat(db.queryForObject("SELECT severity FROM order_fault WHERE dispute_id=?",String.class,review))
        .isEqualTo("CRITICAL");
    assertThat(db.queryForObject("SELECT count(*) FROM order_dispute WHERE incident=?",Integer.class,"cod48-"+first)).isOne();
    db.update("UPDATE order_delivery SET completed_at=now()-interval '49 hours' WHERE order_id=?",first);
    db.update("""
        INSERT INTO cod_handover_event(order_id,revision,status,amount,note,actor_id,recorded_at)
        VALUES(?,1,'SUBMITTED',2500000,'',?,now()-interval '48 hours')
        """,first,id);
    assertThat(codLimits.read(id).timeBlocked()).isFalse();
    assertThat(codLimits.read(id).awaiting()).isEqualTo(2500000);
    assertThat(codLimits.read(id).amountBlocked()).isTrue();
    codLimits.alert();
    assertThat(db.queryForObject("SELECT count(*) FROM order_notification WHERE kind='COD_LIMIT_REVIEW'",
        Integer.class)).isOne();
    mvc.perform(post("/api/admin/orders/"+first+"/cod-handover").cookie(staff).with(csrf())
        .contentType("application/json").content("{\"revision\":1,\"amount\":1000000,\"note\":\"Partial\"}"))
        .andExpect(status().isOk());
    assertThat(codLimits.read(id).balance()).isEqualTo(4000000);
    assertThat(codLimits.read(id).oldestMinutes()).isBetween(60L,61L);
    db.update("UPDATE order_delivery SET completed_at=now()-interval '25 hours' WHERE order_id=?",ids.get(1));
    mvc.perform(post(start).cookie(shipper).with(csrf())).andExpect(status().isConflict());
    mvc.perform(put(next).cookie(staff).with(csrf()).contentType("application/json").content(assign))
        .andExpect(status().isConflict());
    db.update("UPDATE order_delivery SET completed_at=now() WHERE order_id=?",ids.get(1));
    mvc.perform(post(start).cookie(shipper).with(csrf())).andExpect(status().isOk());
    db.update("UPDATE order_delivery SET completed_at=now()-interval '25 hours' WHERE order_id=?",ids.get(1));
    mvc.perform(post(start).cookie(shipper).with(csrf())).andExpect(status().isOk());
  }

  @Test
  void codHandoverKeepsHistoryAcrossDiscrepancyAndRejectsStaleWrites() throws Exception {
    var shipper = register("cod-shipper@test.local");
    var other = register("cod-other@test.local");
    var staff = admin();
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email LIKE 'cod-%@test.local'");
    approveTestStaff();
    long shipperId = db.queryForObject("SELECT id FROM app_user WHERE email='cod-shipper@test.local'", Long.class);
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    db.update("""
        INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status,completed_at,completion_key,cod_collected)
        VALUES (?,?,?,'DELIVERED',CURRENT_TIMESTAMP,?,?)
        """, order.id(), shipperId, adminId, UUID.randomUUID().toString(), order.total());

    mvc.perform(post("/api/admin/staff/"+shipperId+"/exit").cookie(staff).with(csrf())).andExpect(status().isBadRequest());
    String handover = "/api/shipper/deliveries/" + order.id() + "/cod-handover";
    String verify = "/api/admin/orders/" + order.id() + "/cod-handover";
    mvc.perform(get(handover).cookie(other)).andExpect(status().isNotFound());
    mvc.perform(get(verify).cookie(customer)).andExpect(status().isForbidden());
    mvc.perform(get(verify).cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.revision").value(0));
    mvc.perform(get("/api/admin/deliveries").param("openCod", "true").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].orderId").value(order.id()))
        .andExpect(jsonPath("$[0].codHandoverStatus").value("PENDING"));
    mvc.perform(get("/api/admin/orders").param("actionStatus", "COD_TRANSFERRING").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("DELIVERED"))
        .andExpect(jsonPath("$[0].codHandoverStatus").value("PENDING"));
    mvc.perform(get("/api/shipper/deliveries").param("openCod", "true").cookie(other))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    String submit = "{\"revision\":0}";
    mvc.perform(post(verify).cookie(staff).with(csrf()).contentType("application/json")
        .content(mapper.writeValueAsString(Map.of("amount", order.total(), "revision", 0))))
        .andExpect(status().isConflict());
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(handover).cookie(shipper).with(csrf()).contentType("application/json").content(submit))
          .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"))
          .andExpect(jsonPath("$.history.length()").value(1));
    }
    mvc.perform(get("/api/admin/orders").param("actionStatus", "COD_AWAITING_RECONCILIATION")
        .param("issues", "true").cookie(staff)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].codHandoverStatus").value("SUBMITTED"));
    mvc.perform(post(verify).cookie(staff).with(csrf()).contentType("application/json")
        .content("{\"revision\":1,\"amount\":0}")).andExpect(status().isBadRequest());
    mvc.perform(post(verify).cookie(staff).with(csrf()).contentType("application/json")
        .content("{\"revision\":1,\"amount\":1.5,\"note\":\"Synthetic discrepancy\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(post(verify).cookie(staff).with(csrf()).contentType("application/json")
        .content("{\"revision\":1,\"amount\":0,\"note\":\"Synthetic discrepancy\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISCREPANCY"));
    mvc.perform(get("/api/admin/orders").param("actionStatus", "COD_TRANSFERRING").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$[0].codHandoverStatus").value("DISCREPANCY"));
    mvc.perform(post(handover).cookie(shipper).with(csrf()).contentType("application/json")
        .content("{\"revision\":2}")).andExpect(status().isBadRequest());
    mvc.perform(post(handover).cookie(shipper).with(csrf()).contentType("application/json")
        .content("{\"revision\":2,\"note\":\"Synthetic correction\"}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUBMITTED"));
    String receipt = mapper.writeValueAsString(Map.of("amount", order.total(), "revision", 3));
    for (int attempt = 0; attempt < 2; attempt++) {
      mvc.perform(post(verify).cookie(staff).with(csrf()).contentType("application/json").content(receipt))
          .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECEIVED"))
          .andExpect(jsonPath("$.history.length()").value(4));
    }
    mvc.perform(post(handover).cookie(shipper).with(csrf()).contentType("application/json").content(submit))
        .andExpect(status().isConflict());
    assertThat(db.queryForObject("SELECT cod_collected FROM order_delivery WHERE order_id=?", Long.class, order.id()))
        .isEqualTo(order.total());
    mvc.perform(get("/api/admin/deliveries").param("openCod", "true").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    mvc.perform(get("/api/admin/orders").param("actionStatus", "COD_AWAITING_RECONCILIATION").cookie(staff))
        .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @Transactional
  void combinedExchangeReturnsTwoUnitsAndReservesOneReplacement(boolean sameProduct) throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var returned = sameProduct ? List.of(new OrderInput.Line(1, 2))
        : List.of(new OrderInput.Line(1, 1), new OrderInput.Line(3, 1));
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", returned));
    db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
    db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
    long budget = db.queryForObject("SELECT SUM(unit_price * quantity) FROM order_item WHERE order_id=?", Long.class, order.id());
    db.update("UPDATE product SET list_price=100000,discount_percent=0 WHERE id IN (1,3)");
    db.update("UPDATE product SET list_price=?,discount_percent=0,stock=1 WHERE id=2", budget);
    db.update("UPDATE product SET list_price=?,discount_percent=0 WHERE id=6", budget + 1);

    String path = "/api/orders/" + order.id() + "/exchanges";
    mvc.perform(get(path).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.replacements[0].id").value(2))
        .andExpect(jsonPath("$.replacements[0].price").value(budget));
    var items = sameProduct ? List.of(Map.of("productId", 1, "quantity", 2))
        : List.of(Map.of("productId", 1, "quantity", 1), Map.of("productId", 3, "quantity", 1));
    var input = new HashMap<String, Object>(Map.of("requestKey", UUID.randomUUID(), "reason", "Synthetic combined exchange",
        "contact", Map.of("recipient", "Sample", "phone", "0900000000", "address", "Synthetic delivery address"),
        "items", items, "combinedReplacementProductId", 6));
    var video = new MockMultipartFile("files", "opening.mp4", "video/mp4",
        new byte[]{0, 0, 0, 0, 'f', 't', 'y', 'p', 0, 0, 0, 0, 0, 0, 0, 0});
    mvc.perform(multipart(path)
        .file(new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(input)))
        .file(video).cookie(customer).with(csrf())).andExpect(status().isBadRequest());

    input.put("combinedReplacementProductId", 2);
    var request = new MockMultipartFile("request", "", "application/json", mapper.writeValueAsBytes(input));
    mvc.perform(multipart(path).file(request).file(video).cookie(customer).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.requests[0].lines[0].quantity").value(sameProduct ? 2 : 1))
        .andExpect(jsonPath("$.requests[0].lines[0].replacementQuantity").value(1))
        .andExpect(jsonPath("$.requests[0].lines[0].replacementUnitPrice").value(budget));
    mvc.perform(multipart(path).file(request).file(video).cookie(customer).with(csrf()))
        .andExpect(status().isOk()).andExpect(jsonPath("$.requests.length()").value(1));
    long exchange = db.queryForObject("SELECT id FROM order_exchange WHERE order_id=?", Long.class, order.id());
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    exchanges.transition(exchange, adminId, "APPROVED", null, false);
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=2", Integer.class)).isZero();
    var staff = admin();
    var label = mvc.perform(get("/api/admin/exchanges/" + exchange + "/replacement-label").cookie(staff))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    try (var document = Loader.loadPDF(label)) {
      assertThat(new PDFTextStripper().getText(document)).contains("Serum cấp ẩm Dew Drops")
          .doesNotContain("Sữa rửa mặt Daily Balance", "Kem dưỡng Soft Cloud");
    }
    db.update("UPDATE order_exchange SET status='COMPLETED',completed_at=CURRENT_TIMESTAMP WHERE id=?", exchange);
    mvc.perform(get(path).cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.eligibleItems.length()").value(1))
        .andExpect(jsonPath("$.eligibleItems[0].productId").value(2))
        .andExpect(jsonPath("$.eligibleItems[0].quantity").value(1));
    mvc.perform(get("/api/orders/" + order.id() + "/after-sale").cookie(customer)).andExpect(status().isOk())
        .andExpect(jsonPath("$.reviewProducts.length()").value(1))
        .andExpect(jsonPath("$.reviewProducts[0].productId").value(2));
  }

  @Test
  void concurrentExchangeApprovalsReserveTheLastReplacementOnce() throws Exception {
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    var ordered = new ArrayList<Long>();
    for (int i = 0; i < 2; i++) {
      var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
          "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
      db.update("UPDATE shop_order SET status='DELIVERED',delivered_at=CURRENT_TIMESTAMP WHERE id=?", order.id());
      db.update("UPDATE order_payment SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE order_id=?", order.id());
      ordered.add(order.id());
    }
    db.update("UPDATE product SET stock=1 WHERE id=1");
    var requests = ordered.stream().map(id -> {
      var input = new vn.moc.aftersale.ExchangeController.Request(UUID.randomUUID(), "Synthetic exchange request",
          List.of(new vn.moc.aftersale.ExchangeController.Item(1, 1, 1L, null, null)),
          new vn.moc.order.OrderContact("Synthetic recipient", "0900000000", "Synthetic exchange address"), null);
      byte[] video = {0, 0, 0, 0, 'f', 't', 'y', 'p', 0, 0, 0, 0, 0, 0, 0, 0};
      return exchanges.request(id, owner, input, List.of(new vn.moc.aftersale.ExchangeEvidence("video/mp4", video)))
          .requests().get(0).id();
    }).toList();

    var start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      var attempts = requests.stream().map(id -> pool.submit(() -> {
        start.await();
        try {
          exchanges.transition(id, adminId, "APPROVED", null, false);
          return true;
        } catch (vn.moc.common.ApiException error) {
          assertThat(error.status.value()).isEqualTo(400);
          return false;
        }
      })).toList();
      start.countDown();
      assertThat(List.of(attempts.get(0).get(10, TimeUnit.SECONDS), attempts.get(1).get(10, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    } finally {
      pool.shutdownNow();
    }
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isZero();
    assertThat(db.queryForList("SELECT status FROM order_exchange WHERE id IN (?,?)", String.class,
        requests.get(0), requests.get(1))).containsExactlyInAnyOrder("APPROVED", "REQUESTED");
  }

  @Test
  void deliveryCompletionRacingWithPreviousMonthSettlementStaysInItsVietnamMonth() throws Exception {
    register("payroll-race@test.local");
    db.update("UPDATE app_user SET role='SHIPPER' WHERE email='payroll-race@test.local'");
    approveTestStaff();
    long shipperId = db.queryForObject("SELECT id FROM app_user WHERE email='payroll-race@test.local'", Long.class);
    long adminId = db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
    long owner = db.queryForObject("SELECT id FROM app_user WHERE email='customer@test.local'", Long.class);
    var actor = new vn.moc.auth.CurrentUser(shipperId, "payroll-race@test.local", "Sample", "SHIPPER");
    var order = orders.place(owner, new OrderInput(UUID.randomUUID(), "Sample", "0900000000",
        "Synthetic delivery address", "COD", List.of(new OrderInput.Line(1, 1))));
    db.update("UPDATE shop_order SET status='SHIPPING' WHERE id=?", order.id());
    db.update("INSERT INTO order_delivery(order_id,shipper_id,assigned_by,status) VALUES (?,?,?,'OUT_FOR_DELIVERY')",
        order.id(), shipperId, adminId);
    var zone = ZoneId.of("Asia/Ho_Chi_Minh");
    String closedMonth = java.time.YearMonth.now(zone).minusMonths(1).toString();
    var saved = payroll.save(shipperId, closedMonth, 1000, 500, 0);
    var start = new CountDownLatch(1);
    var pool = Executors.newFixedThreadPool(2);
    try {
      var completion = pool.submit(() -> {
        start.await();
        return deliveries.complete(order.id(), UUID.randomUUID(), order.total(), "", new byte[] {1}, actor);
      });
      var settlement = pool.submit(() -> {
        start.await();
        return payroll.markPaid(shipperId, closedMonth, 0, saved.revision(), adminId);
      });
      start.countDown();
      var delivered = completion.get(10, TimeUnit.SECONDS);
      var paid = settlement.get(10, TimeUnit.SECONDS);
      assertThat(paid.paidAt()).isNotNull();
      assertThat(paid.deliveryCount()).isZero();
      String deliveryMonth = java.time.YearMonth.from(delivered.completedAt().atZoneSameInstant(zone)).toString();
      var current = payroll.mine(shipperId, deliveryMonth);
      assertThat(current.deliveryCount()).isEqualTo(1);
      assertThat(current.breakdown().shifts()).anyMatch(s -> s.ends().equals("24:00") && s.planned() == 1440);
      assertThat(payroll.mine(shipperId, closedMonth)).isEqualTo(paid);
    } finally {
      pool.shutdownNow();
    }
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
  void interruptedCheckoutCanRetryWithoutDuplicate() throws Exception {
    String body = payload(UUID.randomUUID().toString(), 1);
    String token = UUID.randomUUID().toString();
    db.execute("""
        CREATE FUNCTION moc_test.interrupt_stock() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'synthetic interruption' USING ERRCODE='40001'; END; $$
        """);
    try {
      db.execute("""
          CREATE TRIGGER interrupt_stock AFTER UPDATE OF stock ON product
          FOR EACH ROW WHEN (NEW.stock < OLD.stock)
          EXECUTE FUNCTION moc_test.interrupt_stock()
          """);
      mvc.perform(post("/api/guest/orders").with(csrf()).header("X-Guest-Checkout", token)
          .contentType("application/json").content(body))
          .andExpect(status().isServiceUnavailable())
          .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After","5"));
    } finally {
      db.execute("DROP FUNCTION moc_test.interrupt_stock() CASCADE");
    }
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(30);
    assertThat(db.queryForObject("SELECT count(*) FROM shop_order", Integer.class)).isZero();
    assertThat(db.queryForObject("SELECT count(*) FROM order_payment", Integer.class)).isZero();
    for (int i=0; i<2; i++) {
      mvc.perform(post("/api/guest/orders").with(csrf()).header("X-Guest-Checkout", token)
          .contentType("application/json").content(body)).andExpect(status().isCreated());
    }
    assertThat(db.queryForObject("SELECT count(*) FROM shop_order", Integer.class)).isOne();
    assertThat(db.queryForObject("SELECT stock FROM product WHERE id=1", Integer.class)).isEqualTo(29);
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
