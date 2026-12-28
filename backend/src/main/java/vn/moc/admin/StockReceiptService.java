package vn.moc.admin;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;

@Service
public class StockReceiptService {
  private static final String SUMMARY = """
      SELECT r.id,r.source,r.note,r.created_at,u.name AS created_by,
        COUNT(l.product_id) AS lines,COALESCE(SUM(l.quantity),0) AS quantity,
        r.supplier_id,r.supplier_name
      FROM stock_receipt r JOIN app_user u ON u.id=r.created_by
      LEFT JOIN stock_receipt_line l ON l.receipt_id=r.id
      """;
  private static final RowMapper<Summary> SUMMARY_MAPPER = (rs, n) -> new Summary(
      rs.getLong(1), rs.getString(2), rs.getString(3), rs.getObject(4, OffsetDateTime.class),
      rs.getString(5), rs.getInt(6), rs.getLong(7), rs.getObject(8, Long.class), rs.getString(9));
  private final JdbcTemplate db;
  private final NamedParameterJdbcTemplate named;

  public StockReceiptService(JdbcTemplate db) {
    this.db = db;
    this.named = new NamedParameterJdbcTemplate(db);
  }

  public record Summary(long id, String source, String note, OffsetDateTime createdAt, String createdBy,
      int lineCount, long quantity, Long supplierId, String supplierName) {}
  public record Line(long productId, String sku, String productName, int quantity,
      String code, LocalDate made, LocalDate expiry) {}
  public record Receipt(Summary summary, List<Line> items) {}
  private record Product(long id, String sku, String name, int stock, long supplierId, long cost) {}

  public List<Summary> list(int offset) {
    return db.query(SUMMARY + " GROUP BY r.id,u.name ORDER BY r.id DESC LIMIT 26 OFFSET ?", SUMMARY_MAPPER, offset);
  }

  public Receipt detail(long id) {
    var summary = db.query(SUMMARY + " WHERE r.id=? GROUP BY r.id,u.name", SUMMARY_MAPPER, id)
        .stream().findFirst().orElseThrow(ApiException::missing);
    var lines = db.query("""
        SELECT r.product_id,r.sku,r.product_name,r.quantity,l.code,l.made,l.expiry
        FROM stock_receipt_line r LEFT JOIN stock_lot l ON l.receipt_id=r.receipt_id AND l.product_id=r.product_id
        WHERE r.receipt_id=? ORDER BY r.product_id
        """, (rs, n) -> new Line(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
        rs.getString(5), rs.getObject(6, LocalDate.class), rs.getObject(7, LocalDate.class)), id);
    return new Receipt(summary, lines);
  }

  /** Creates one lot per line. Products missing from unitCosts use their current cost price. */
  @Transactional
  public Receipt manual(StockReceiptController.Manual input, long staff, Map<Long, Long> unitCosts) {
    var items = new LinkedHashMap<Long, StockReceiptController.Item>();
    for (var item : input.items()) {
      if (items.putIfAbsent(item.productId(), item) != null)
        throw ApiException.bad("Mỗi sản phẩm chỉ được xuất hiện một lần trong phiếu nhập");
    }
    var inserted = db.queryForList("""
        INSERT INTO stock_receipt(request_key,created_by,source,note,supplier_id,supplier_name)
        SELECT ?,?,'MANUAL',?,id,name FROM supplier WHERE id=?
        ON CONFLICT(request_key) DO NOTHING RETURNING id
        """, Long.class, input.requestKey(), staff, input.note() == null ? "" : input.note().trim(), input.supplierId());
    if (inserted.isEmpty()) {
      var existing = db.queryForList("""
          SELECT id FROM stock_receipt WHERE request_key=? AND created_by=? AND source='MANUAL'
          """, Long.class, input.requestKey(), staff).stream().findFirst();
      if (existing.isPresent()) return detail(existing.get());
      if (Boolean.FALSE.equals(db.queryForObject(
          "SELECT EXISTS (SELECT 1 FROM supplier WHERE id=?)", Boolean.class, input.supplierId())))
        throw ApiException.bad("Nhà cung cấp không tồn tại");
      throw ApiException.missing();
    }
    long id = inserted.get(0);
    for (var item : items.values())
      new PurchaseController.Batch(item.productId(), item.code(), item.made(), item.expiry()).validateDates();
    var products = named.query("""
        SELECT id,sku,name,stock,supplier_id,cost_price FROM product WHERE id IN (:ids) ORDER BY id FOR UPDATE
        """, Map.of("ids", items.keySet()),
        (rs, n) -> new Product(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getLong(5),
            rs.getLong(6)));
    if (products.size() != items.size()) {
      var missing = new LinkedHashSet<>(items.keySet());
      products.forEach(product -> missing.remove(product.id()));
      throw ApiException.bad("Cần tạo sản phẩm trước khi nhập kho. Không tìm thấy: " + missing.iterator().next());
    }
    for (var product : products) {
      if (product.supplierId() != input.supplierId())
        throw ApiException.bad("Sản phẩm " + product.sku() + " không thuộc nhà cung cấp đã chọn");
      var item = items.get(product.id());
      int quantity = item.quantity();
      if ((long) product.stock() + quantity > Integer.MAX_VALUE)
        throw ApiException.bad("Tồn kho vượt giới hạn cho SKU " + product.sku());
      db.update("UPDATE product SET stock=stock+? WHERE id=?", quantity, product.id());
      db.update("INSERT INTO stock_receipt_line(receipt_id,product_id,sku,product_name,quantity) VALUES(?,?,?,?,?)",
          id, product.id(), product.sku(), product.name(), quantity);
      db.update("INSERT INTO stock_lot(product_id,receipt_id,code,made,expiry,quantity,unit_cost) VALUES(?,?,?,?,?,?,?)",
          product.id(), id, item.code().trim(), item.made(), item.expiry(), quantity,
          unitCosts.getOrDefault(product.id(), product.cost()));
    }
    return detail(id);
  }
}
