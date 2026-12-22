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
@RequestMapping("/api/admin/inventory")
class InventoryController {
  private final JdbcTemplate db;
  InventoryController(JdbcTemplate db) { this.db=db; }

  record Row(long productId,String sku,String name,Long lotId,String code,LocalDate made,LocalDate expiry,
      int quantity,LocalDate nextDate,Long receiptId) {}
  record Check(@Positive long productId,@Positive Long lotId,@Min(0) int expected,@Min(0) int actual,
      @NotBlank @Size(max=300) String note,@NotNull LocalDate nextDate) {}
  record History(String sku,String code,int expected,int actual,String note,String staff,String recorded) {}
  record Register(List<Row> rows,List<History> history) {}
  record Assign(@Valid @NotNull PurchaseController.Batch lot,@Min(1) int quantity,@NotNull UUID requestKey) {}

  private static final String UNKNOWN = "p.stock-coalesce((SELECT sum(quantity) FROM stock_lot WHERE product_id=p.id),0)";

  @GetMapping
  Register list() {
    var rows=db.query("""
        WITH bins AS (
          SELECT product_id,id,code,made,expiry,quantity,receipt_id FROM stock_lot
          UNION ALL SELECT p.id,NULL,NULL,NULL,NULL,%s,NULL FROM product p
        )
        SELECT p.id,p.sku,p.name,b.id,b.code,b.made,b.expiry,b.quantity,
          (SELECT next_date FROM inventory_check WHERE product_id=p.id AND lot_id IS NOT DISTINCT FROM b.id
           ORDER BY id DESC LIMIT 1),b.receipt_id
        FROM bins b JOIN product p ON p.id=b.product_id ORDER BY b.expiry,p.sku,b.id
        """.formatted(UNKNOWN),(r,n)->new Row(r.getLong(1),r.getString(2),r.getString(3),r.getObject(4,Long.class),
        r.getString(5),r.getObject(6,LocalDate.class),r.getObject(7,LocalDate.class),r.getInt(8),
        r.getObject(9,LocalDate.class),r.getObject(10,Long.class)));
    return new Register(rows,db.query("""
        SELECT p.sku,l.code,c.expected,c.actual,c.note,u.name,c.checked_at FROM inventory_check c
        JOIN product p ON p.id=c.product_id JOIN app_user u ON u.id=c.checked_by
        LEFT JOIN stock_lot l ON l.id=c.lot_id ORDER BY c.id DESC LIMIT 100
        """,(r,n)->new History(r.getString(1),r.getString(2),r.getInt(3),r.getInt(4),r.getString(5),r.getString(6),
        r.getTimestamp(7).toInstant().toString())));
  }

  private int lock(long product,Long lot) {
    if(db.queryForList("SELECT id FROM product WHERE id=? FOR UPDATE",product).isEmpty()) throw ApiException.missing();
    if(lot==null) return db.queryForObject("SELECT "+UNKNOWN+" FROM product p WHERE id=?",Integer.class,product);
    return db.queryForList("SELECT quantity FROM stock_lot WHERE id=? AND product_id=? FOR UPDATE",Integer.class,lot,product)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  @PostMapping("/lots")
  @Transactional
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void assign(@RequestBody @Valid Assign a) {
    var b=a.lot();
    int left=lock(b.productId(),null);
    if(!db.queryForList("SELECT id FROM stock_lot WHERE request_key=?",a.requestKey()).isEmpty()) return;
    if(left<a.quantity()) throw ApiException.bad("Vượt tồn chưa phân lô");
    if(b.made().isAfter(Inventory.today()) || !b.expiry().isAfter(b.made())) throw ApiException.bad("Ngày lô không hợp lệ");
    db.update("""
        INSERT INTO stock_lot(product_id,code,made,expiry,quantity,unit_cost,request_key)
        SELECT id,?,?,?,?,cost_price,? FROM product WHERE id=?
        """,b.code().trim(),b.made(),b.expiry(),a.quantity(),a.requestKey(),b.productId());
  }

  @PostMapping("/checks")
  @Transactional
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void count(@RequestBody @Valid Check c,@AuthenticationPrincipal CurrentUser actor) {
    if(!c.nextDate().isAfter(Inventory.today())) throw ApiException.bad("Ngày kiểm tiếp theo phải sau hôm nay");
    if(lock(c.productId(),c.lotId())!=c.expected()) throw ApiException.bad("Tồn kho đã thay đổi, vui lòng tải lại");
    db.update("UPDATE product SET stock=stock+? WHERE id=?",c.actual()-c.expected(),c.productId());
    if(c.lotId()!=null) db.update("UPDATE stock_lot SET quantity=? WHERE id=?",c.actual(),c.lotId());
    db.update("""
        INSERT INTO inventory_check(product_id,lot_id,expected,actual,note,checked_by,next_date) VALUES(?,?,?,?,?,?,?)
        """,c.productId(),c.lotId(),c.expected(),c.actual(),c.note().trim(),actor.id(),c.nextDate());
  }
}
