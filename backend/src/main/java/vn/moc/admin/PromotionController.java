package vn.moc.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin/promotions")
public class PromotionController {
  private final JdbcTemplate db;
  PromotionController(JdbcTemplate db) { this.db = db; }

  record Campaign(@NotBlank @Pattern(regexp="[a-zA-Z0-9_-]{3,32}") String code,
      @NotBlank @Size(max=120) String name, @NotNull LocalDate starts, @NotNull LocalDate ends,
      boolean percent, @Positive @Max(1000000000) long value, @Min(0) long minimum,
      @Min(0) long ceiling, @Positive int quota) {}

  private static final String USAGE = """
      SELECT count(*) FROM shop_order WHERE promo_code=p.code AND status<>'CANCELLED'
      """;

  @GetMapping
  List<Map<String,Object>> list() {
    return db.queryForList("SELECT p.*,("+USAGE+") AS used FROM promotion p ORDER BY starts DESC,code");
  }

  @PostMapping
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void create(@RequestBody @Valid Campaign c) {
    if (c.ends().isBefore(c.starts()) || c.percent() && c.value()>100)
      throw ApiException.bad("Kiểm tra ngày chiến dịch và mức giảm");
    if (db.update("""
        INSERT INTO promotion(code,name,starts,ends,percent,value,minimum,ceiling,quota)
        VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
        """, c.code().toUpperCase(Locale.ROOT), c.name().trim(), c.starts(), c.ends(), c.percent(),
        c.value(), c.minimum(), c.ceiling(), c.quota())==0) throw ApiException.bad("Mã đã tồn tại");
  }

  @PutMapping("/{code}")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void toggle(@PathVariable String code, @RequestParam boolean enabled) {
    if(db.update("UPDATE promotion SET enabled=? WHERE code=?",enabled,code)==0) throw ApiException.missing();
  }

  public static long discount(JdbcTemplate db, String code, long subtotal, boolean lock) {
    String key = code.trim().toUpperCase(Locale.ROOT);
    if(lock) db.queryForList("SELECT code FROM promotion WHERE code=? FOR UPDATE",key);
    var result = db.query("SELECT p.*,("+USAGE+") AS used FROM promotion p WHERE code=? AND enabled AND ? BETWEEN starts AND ends",
        (rs,n) -> {
          if(rs.getLong("used")>=rs.getInt("quota")) throw ApiException.bad("Mã đã hết lượt sử dụng");
          if(subtotal<rs.getLong("minimum")) throw ApiException.bad("Chưa đủ giá trị tối thiểu của mã");
          long amount=rs.getLong("value");
          if(rs.getBoolean("percent")) amount=subtotal*amount/100;
          long ceiling=rs.getLong("ceiling");
          if(ceiling>0) amount=Math.min(amount,ceiling);
          if(amount<=0 || amount>=subtotal) throw ApiException.bad("Tổng sau giảm phải lớn hơn 0 đồng");
          return amount;
        },key,Inventory.today());
    return result.stream().findFirst().orElseThrow(()->ApiException.bad("Mã không hợp lệ hoặc ngoài thời gian áp dụng"));
  }
}
