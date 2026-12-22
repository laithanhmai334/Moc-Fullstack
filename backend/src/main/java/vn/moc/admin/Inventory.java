package vn.moc.admin;

import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.moc.common.ApiException;

/** Mutations share the parent transaction. Lock the product before any of its lots. */
public final class Inventory {
  private Inventory() {}
  public static LocalDate today() { return LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")); }

  private record Lot(long id, int quantity, long cost) {}
  public static void take(JdbcTemplate db, long product, int quantity, Long order, Long exchange) {
    long fallback = db.queryForObject("SELECT cost_price FROM product WHERE id=? FOR UPDATE", Long.class, product);
    if (db.update("UPDATE product SET stock=stock-? WHERE id=? AND sellable(id,stock)>=?",
        quantity, product, quantity) != 1) throw ApiException.bad("Không đủ tồn kho còn hạn cho sản phẩm #" + product);
    int remaining = quantity;
    long cost = 0;
    for (Lot lot : db.query("""
        SELECT id,quantity,unit_cost FROM stock_lot WHERE product_id=? AND quantity>0 AND expiry>=?
        ORDER BY expiry,id FOR UPDATE
        """, (r,n) -> new Lot(r.getLong(1),r.getInt(2),r.getLong(3)),product,today())) {
      int used = Math.min(remaining, lot.quantity());
      db.update("UPDATE stock_lot SET quantity=quantity-? WHERE id=?",used,lot.id());
      db.update("INSERT INTO stock_allocation(lot_id,order_id,exchange_id,quantity) VALUES(?,?,?,?)",
          lot.id(),order,exchange,used);
      cost += used * lot.cost();
      remaining -= used;
      if (remaining == 0) break;
    }
    if (order != null) db.update("UPDATE order_item SET line_cost=? WHERE order_id=? AND product_id=?",
        cost + remaining * fallback,order,product);
  }

  public static void restore(JdbcTemplate db, long product, int quantity, Long order, Long exchange) {
    if (db.update("UPDATE product SET stock=stock+? WHERE id=?", quantity,product)!=1)
      throw ApiException.bad("Không thể hoàn tồn kho");
    for (Lot lot : db.query("""
        SELECT l.id,a.quantity-a.restored,l.unit_cost FROM stock_allocation a JOIN stock_lot l ON l.id=a.lot_id
        WHERE l.product_id=? AND (a.order_id=? OR a.exchange_id=?) AND a.restored<a.quantity
        ORDER BY l.expiry,l.id FOR UPDATE
        """,(r,n)->new Lot(r.getLong(1),r.getInt(2),r.getLong(3)),product,order,exchange)) {
      int restored = Math.min(quantity,lot.quantity());
      db.update("UPDATE stock_lot SET quantity=quantity+? WHERE id=?",restored,lot.id());
      db.update("UPDATE stock_allocation SET restored=restored+? WHERE lot_id=? AND (order_id=? OR exchange_id=?)",
          restored,lot.id(),order,exchange);
      quantity -= restored;
      if (quantity == 0) break;
    }
  }
}
