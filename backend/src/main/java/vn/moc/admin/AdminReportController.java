package vn.moc.admin;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
  private final JdbcTemplate db;

  public AdminReportController(JdbcTemplate db) {
    this.db = db;
  }

  public record Orders(String status, long count) {}
  public record Sales(LocalDate date, long paidOrders, long amount) {}
  public record Stock(long productId, String sku, String name, int stock) {}
  public record Report(List<Orders> orders, List<Sales> dailySales, List<Stock> lowStock) {}

  @GetMapping
  @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
  public Report report(@RequestParam LocalDate from, @RequestParam LocalDate to) {
    long days = ChronoUnit.DAYS.between(from, to);
    if (days < 0 || days >= 366 || from.getYear() < 2000 || to.getYear() > 9999)
      throw ApiException.bad("Chọn khoảng thời gian từ 1 đến 366 ngày");
    var start = from.atStartOfDay(VIETNAM).toOffsetDateTime();
    var end = to.plusDays(1).atStartOfDay(VIETNAM).toOffsetDateTime();
    var orders = db.query("""
        SELECT status,COUNT(*) FROM shop_order WHERE created_at>=? AND created_at<? GROUP BY status ORDER BY status
        """, (rs, n) -> new Orders(rs.getString(1), rs.getLong(2)), start, end);
    var sales = db.query("""
        SELECT (p.paid_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS day,COUNT(*),SUM(o.total)
        FROM order_payment p JOIN shop_order o ON o.id=p.order_id
        WHERE p.status='PAID' AND o.status<>'CANCELLED' AND p.paid_at>=? AND p.paid_at<?
        GROUP BY day ORDER BY day DESC
        """, (rs, n) -> new Sales(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3)), start, end);
    var stock = db.query("""
        SELECT id,sku,name,sellable(id,stock) AS stock FROM product WHERE active AND sellable(id,stock)<=5 ORDER BY stock,id LIMIT 25
        """, (rs, n) -> new Stock(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4)));
    return new Report(orders, sales, stock);
  }
}
