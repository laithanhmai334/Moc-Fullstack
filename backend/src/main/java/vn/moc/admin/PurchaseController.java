package vn.moc.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin")
public class PurchaseController {
  private final JdbcTemplate db;
  private final StockReceiptService receipts;

  PurchaseController(JdbcTemplate db, StockReceiptService receipts) {
    this.db=db;
    this.receipts=receipts;
  }

  // Eight digits covers 1900/1800 hotlines. Phone and email may be blank, but not both.
  record Partner(@NotBlank @Size(max=150) String name,
      @Pattern(regexp="|(?=(?:\\D*\\d){8,15}\\D*$)[+0-9 ().-]{8,20}",
          message="Điện thoại cần 8 đến 15 chữ số") String phone,
      @Email(regexp="|\\S+@\\S+\\.\\S+", message="Email không hợp lệ") @Size(max=254) String email,
      @Size(max=300) String address, @Size(max=200) String contact) {
    Partner {
      name = clean(name);
      phone = clean(phone);
      email = clean(email);
      address = clean(address);
      contact = clean(contact);
    }
  }

  private static String clean(String value) {
    return value == null ? "" : value.replaceAll("(?U)\\s+", " ").trim();
  }

  private void check(Partner partner, long exceptId) {
    if (partner.phone().isEmpty() && partner.email().isEmpty())
      throw ApiException.bad("Nhập điện thoại hoặc email của nhà cung cấp");
    // Serialize directory edits, including concurrent inserts with different casing.
    db.execute("LOCK TABLE supplier IN SHARE ROW EXCLUSIVE MODE");
    if (db.queryForList("SELECT name FROM supplier WHERE id<>?", String.class, exceptId)
        .stream().anyMatch(name -> clean(name).equalsIgnoreCase(partner.name())))
      throw ApiException.bad("Tên nhà cung cấp đã tồn tại");
  }
  record Line(@Positive long productId, @Min(1) @Max(100000) int quantity, @Positive @Max(1000000000) long unitCost) {}
  record Purchase(@NotNull UUID requestKey, @Positive long supplierId, @NotNull LocalDate dueDate,
      @NotEmpty @Size(max=50) List<@Valid @NotNull Line> lines) {}
  record Batch(@Positive long productId, @NotBlank @Size(max=80) String code,
      @NotNull LocalDate made, @NotNull LocalDate expiry) {
    void validateDates() {
      if(made.isAfter(Inventory.today()) || !made.isBefore(expiry) || expiry.isBefore(Inventory.today()))
        throw ApiException.bad("Kiểm tra ngày sản xuất và hạn dùng của lô " + code);
    }
  }
  record Delivery(@NotEmpty @Size(max=50) List<@Valid @NotNull Batch> lots) {}
  record Payment(@Positive long amount, @NotBlank @Size(max=100) String reference) {}
  record Summary(long id,long supplierId,String supplier,LocalDate dueDate,boolean cancelled,Long receiptId,long total,long paid) {}
  record Detail(long purchaseId,long productId,String name,int quantity,long unitCost) {}
  record Register(List<Summary> orders,List<Detail> lines,List<Map<String,Object>> partners,List<Map<String,Object>> payments) {}

  static final String SUMMARY = """
      SELECT o.id,o.supplier_id,o.supplier_name,o.due_date,o.cancelled,o.receipt_id,
      (SELECT sum(quantity*unit_cost) FROM purchase_line WHERE purchase_id=o.id) AS total,
      coalesce((SELECT sum(amount) FROM supplier_payment WHERE purchase_id=o.id),0) AS paid
      FROM purchase_order o
      """;

  private List<Summary> summaries(String clause,Object... args) {
    return db.query(SUMMARY+clause,(r,n)->new Summary(r.getLong(1),r.getLong(2),r.getString(3),
        r.getObject(4,LocalDate.class),r.getBoolean(5),r.getObject(6,Long.class),r.getLong(7),r.getLong(8)),args);
  }

  @GetMapping("/purchases")
  Register list() {
    return new Register(summaries(" ORDER BY o.id DESC"),db.query("""
        SELECT purchase_id,product_id,name,quantity,unit_cost FROM purchase_line ORDER BY purchase_id,product_id
        """,(r,n)->new Detail(r.getLong(1),r.getLong(2),r.getString(3),r.getInt(4),r.getLong(5))),
        db.queryForList("SELECT id,name,phone,email,address,contact FROM supplier ORDER BY name"),
        db.queryForList("SELECT purchase_id AS purchase,reference,amount,paid_at AS recorded FROM supplier_payment ORDER BY paid_at DESC"));
  }

  @PostMapping("/partners")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  @Transactional
  void add(@Valid @RequestBody Partner p) {
    check(p, 0);
    if(db.update("INSERT INTO supplier(name,phone,email,address,contact) VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING",
        p.name(),p.phone(),p.email(),p.address(),p.contact())==0)
      throw ApiException.bad("Tên nhà cung cấp đã tồn tại");
  }

  @PutMapping("/partners/{id}")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  @Transactional
  void edit(@PathVariable long id,@Valid @RequestBody Partner p) {
    check(p, id);
    if(db.update("UPDATE supplier SET name=?,phone=?,email=?,address=?,contact=? WHERE id=?",
        p.name(),p.phone(),p.email(),p.address(),p.contact(),id)==0)
      throw ApiException.missing();
  }

  @PostMapping("/purchases")
  @Transactional
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void order(@Valid @RequestBody Purchase p,@AuthenticationPrincipal CurrentUser user) {
    if(p.dueDate().isBefore(Inventory.today()) &&
        db.queryForList("SELECT id FROM purchase_order WHERE request_key=?",Long.class,p.requestKey()).isEmpty())
      throw ApiException.bad("Hạn thanh toán không được trước hôm nay");
    var ids=db.queryForList("""
        INSERT INTO purchase_order(request_key,supplier_id,supplier_name,due_date,created_by)
        SELECT ?,id,name,?,? FROM supplier WHERE id=? ON CONFLICT DO NOTHING RETURNING id
        """,Long.class,p.requestKey(),p.dueDate(),user.id(),p.supplierId());
    if(ids.isEmpty()) {
      var existing=db.queryForList("""
          SELECT id FROM purchase_order WHERE request_key=? AND created_by=? AND supplier_id=? AND due_date=?
          """,Long.class,p.requestKey(),user.id(),p.supplierId(),p.dueDate());
      if(existing.isEmpty() || !purchaseLines(existing.get(0)).equals(
          p.lines().stream().sorted(Comparator.comparingLong(Line::productId)).toList()))
        throw ApiException.bad("Nhà cung cấp không tồn tại hoặc mã yêu cầu đã dùng cho đơn khác");
      return;
    }
    for(Line l:p.lines()) {
      if(db.update("""
          INSERT INTO purchase_line(purchase_id,product_id,name,quantity,unit_cost)
          SELECT ?,id,name,?,? FROM product WHERE id=? AND supplier_id=? ON CONFLICT DO NOTHING
          """,ids.get(0),l.quantity(),l.unitCost(),l.productId(),p.supplierId())!=1)
        throw ApiException.bad("Sản phẩm trùng hoặc không thuộc nhà cung cấp");
    }
  }

  @PostMapping("/purchases/{id}/cancel")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void cancel(@PathVariable long id) {
    if(db.update("UPDATE purchase_order SET cancelled=true WHERE id=? AND receipt_id IS NULL AND NOT cancelled",id)!=1)
      throw ApiException.bad("Đơn không tồn tại, đã hủy hoặc đã nhập kho");
  }

  private List<Line> purchaseLines(long id) {
    return db.query("SELECT product_id,quantity,unit_cost FROM purchase_line WHERE purchase_id=? ORDER BY product_id",
        (r,n)->new Line(r.getLong(1),r.getInt(2),r.getLong(3)),id);
  }

  @PostMapping("/purchases/{id}/receive")
  @Transactional
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void receive(@PathVariable long id,@Valid @RequestBody Delivery delivery,@AuthenticationPrincipal CurrentUser user) {
    var suppliers=db.queryForList("""
        SELECT supplier_id FROM purchase_order WHERE id=? AND NOT cancelled AND receipt_id IS NULL FOR UPDATE
        """,Long.class,id);
    if(suppliers.isEmpty()) throw ApiException.bad("Đơn đã nhận hoặc đã hủy");
    var lines=purchaseLines(id);
    var lots=new HashMap<Long,Batch>();
    for(Batch b:delivery.lots()) lots.put(b.productId(),b);
    if(lines.size()!=delivery.lots().size() || lines.stream().anyMatch(l->!lots.containsKey(l.productId())))
      throw ApiException.bad("Mỗi dòng mua cần đúng một lô nhập");
    var costs=new HashMap<Long,Long>();
    var items=lines.stream().map(l->{
      Batch b=lots.get(l.productId());
      costs.put(l.productId(),l.unitCost());
      return new StockReceiptController.Item(l.productId(),l.quantity(),b.code(),b.made(),b.expiry());
    }).toList();
    long receipt=receipts.manual(new StockReceiptController.Manual(UUID.randomUUID(),suppliers.get(0),
        "Đơn mua #"+id,items),user.id(),costs).summary().id();
    db.update("UPDATE purchase_order SET receipt_id=? WHERE id=?",receipt,id);
  }

  @PostMapping("/purchases/{id}/pay")
  @Transactional
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void pay(@PathVariable long id,@Valid @RequestBody Payment payment,@AuthenticationPrincipal CurrentUser user) {
    if(db.queryForList("SELECT id FROM purchase_order WHERE id=? AND receipt_id IS NOT NULL FOR UPDATE",id).isEmpty())
      throw ApiException.bad("Chỉ thanh toán sau khi nhận hàng");
    Summary s=summaries(" WHERE o.id=?",id).get(0);
    if(payment.amount()>s.total()-s.paid()) throw ApiException.bad("Số tiền vượt công nợ còn lại");
    String reference=clean(payment.reference()).toUpperCase(Locale.ROOT);
    if(reference.isBlank() || reference.length()>100)
      throw ApiException.bad("Mã chứng từ không hợp lệ");
    if(db.update("INSERT INTO supplier_payment(reference,purchase_id,amount,paid_by) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
        reference,id,payment.amount(),user.id())!=1)
      throw ApiException.bad("Trùng mã thanh toán");
  }
}
