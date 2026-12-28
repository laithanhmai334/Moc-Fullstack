package vn.moc.admin;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin")
public class AdminManagementController {
  private final JdbcTemplate db;

  public AdminManagementController(JdbcTemplate db) {
    this.db = db;
  }

  public record Customer(long id, String name, String email, boolean enabled, long orderCount,
      OffsetDateTime lastOrderAt) {}
  public record Review(long orderId, long productId, String productName, String customerName, int rating,
      String content, boolean visible, OffsetDateTime createdAt, String moderationStatus) {}
  public record CustomerStatus(@NotNull Boolean enabled) {}
  public record ReviewStatus(@NotNull Boolean visible) {}

  @GetMapping("/customers")
  List<Customer> customers(@RequestParam(defaultValue="") String q, @RequestParam(defaultValue="0") int page) {
    String search = AdminQuery.search(q);
    return db.query("""
        SELECT u.id,u.name,u.email,u.enabled,COUNT(o.id),MAX(o.created_at)
        FROM app_user u LEFT JOIN shop_order o ON o.user_id=u.id
        WHERE u.role='CUSTOMER' AND (u.name ILIKE ? ESCAPE '!' OR u.email ILIKE ? ESCAPE '!')
        GROUP BY u.id ORDER BY u.id DESC LIMIT 26 OFFSET ?
        """, (rs, n) -> new Customer(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBoolean(4),
        rs.getLong(5), rs.getObject(6, OffsetDateTime.class)), search, search, AdminQuery.offset(page));
  }

  @PatchMapping("/customers/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  public void customerStatus(@PathVariable long id, @Valid @RequestBody CustomerStatus input) {
    if (db.update("UPDATE app_user SET enabled=? WHERE id=? AND role='CUSTOMER'", input.enabled(), id) == 0)
      throw ApiException.missing();
    if (!input.enabled()) db.update("DELETE FROM auth_session WHERE user_id=?", id);
  }

  @GetMapping("/reviews")
  List<Review> reviews(@RequestParam(defaultValue="all") String filter, @RequestParam(defaultValue="0") int page,
      @RequestParam(required = false) Long orderId) {
    String visibility = switch (filter) {
      case "all" -> "";
      case "visible" -> " AND r.visible";
      case "hidden" -> " AND NOT r.visible";
      case "pending" -> " AND r.moderation_status='PENDING'";
      case "flagged" -> " AND r.moderation_status='FLAGGED'";
      case "unchecked" -> " AND r.moderation_status='CHECK_UNAVAILABLE'";
      default -> throw ApiException.bad("Bộ lọc đánh giá không hợp lệ");
    };
    var args = new ArrayList<Object>();
    String orderFilter = "";
    if (orderId != null) {
      if (orderId <= 0) throw ApiException.bad("Mã đơn không hợp lệ");
      orderFilter = " AND r.order_id=?";
      args.add(orderId);
    }
    args.add(AdminQuery.offset(page));
    return db.query("""
        SELECT r.order_id,r.product_id,
          (SELECT i.product_name FROM order_item i WHERE i.order_id=r.order_id AND i.product_id=r.product_id
            ORDER BY i.id LIMIT 1),
          u.name,r.rating,r.content,r.visible,r.created_at,r.moderation_status
        FROM verified_order_review r JOIN app_user u ON u.id=r.user_id WHERE TRUE
        """ + visibility + orderFilter + " ORDER BY r.created_at DESC,r.order_id DESC,r.product_id LIMIT 26 OFFSET ?",
        (rs, n) -> new Review(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
            rs.getInt(5), rs.getString(6), rs.getBoolean(7), rs.getObject(8, OffsetDateTime.class),
            rs.getString(9)), args.toArray());
  }

  @PatchMapping("/reviews/{orderId}/{productId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void reviewVisibility(@PathVariable long orderId, @PathVariable long productId, @Valid @RequestBody ReviewStatus input) {
    if (db.update("UPDATE verified_order_review SET visible=?,moderation_status=? WHERE order_id=? AND product_id=?",
        input.visible(), input.visible() ? "STAFF_APPROVED" : "STAFF_HIDDEN", orderId, productId) == 0)
      throw ApiException.missing();
  }
}
