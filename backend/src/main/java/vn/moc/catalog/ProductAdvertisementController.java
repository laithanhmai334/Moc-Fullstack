package vn.moc.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
public class ProductAdvertisementController {
  private static final String ADMIN_SELECT = """
      SELECT a.*, p.name, p.sku,
        CASE WHEN a.ends_at <= CURRENT_TIMESTAMP THEN 'EXPIRED'
             WHEN NOT p.active THEN 'HIDDEN'
             WHEN a.starts_at > CURRENT_TIMESTAMP THEN 'UPCOMING'
             ELSE 'ACTIVE' END AS status
      FROM product_advertisement a JOIN product p ON p.id = a.product_id
      """;

  private static final RowMapper<AdminAd> ADMIN_MAPPER = (row, index) -> new AdminAd(
      row.getLong("id"), row.getLong("product_id"), row.getString("name"), row.getString("sku"),
      row.getLong("advertised_price"), row.getObject("starts_at", OffsetDateTime.class),
      row.getObject("ends_at", OffsetDateTime.class), row.getString("status"));

  private final JdbcTemplate db;

  public ProductAdvertisementController(JdbcTemplate db) {
    this.db = db;
  }

  public record Input(@NotNull @Positive Long productId,
                      @NotNull @Positive @Digits(integer = 16, fraction = 0)
                      @DecimalMax("9007199254740991") BigDecimal advertisedPrice,
                      @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt) {}

  public record AdminAd(long id, long productId, String productName, String sku, long advertisedPrice,
                        OffsetDateTime startsAt, OffsetDateTime endsAt, String status) {}

  public record PublicAd(long id, long productId, String name, String sku, String category, String bottle,
                         String imageUrl, long advertisedPrice, long sellingPrice, OffsetDateTime endsAt) {}

  @GetMapping("/api/advertisements/current")
  public ResponseEntity<PublicAd> current() {
    var ads = db.query("""
        SELECT a.id, a.product_id, a.advertised_price, a.ends_at, p.name, p.sku, p.bottle,
               p.image_url, p.price, c.name AS category
        FROM product_advertisement a
        JOIN product p ON p.id = a.product_id
        JOIN category c ON c.id = p.category_id
        WHERE p.active AND a.starts_at <= CURRENT_TIMESTAMP AND a.ends_at > CURRENT_TIMESTAMP
        ORDER BY a.starts_at DESC, a.id DESC
        LIMIT 1
        """, (row, index) -> new PublicAd(row.getLong("id"), row.getLong("product_id"),
        row.getString("name"), row.getString("sku"), row.getString("category"), row.getString("bottle"),
        row.getString("image_url"), row.getLong("advertised_price"), row.getLong("price"),
        row.getObject("ends_at", OffsetDateTime.class)));
    return ads.isEmpty() ? ResponseEntity.noContent().build() : ResponseEntity.ok(ads.get(0));
  }

  @GetMapping("/api/admin/advertisements")
  public List<AdminAd> list() {
    return db.query(ADMIN_SELECT + " ORDER BY a.starts_at DESC, a.id DESC", ADMIN_MAPPER);
  }

  @PostMapping("/api/admin/advertisements")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public AdminAd create(@Valid @RequestBody Input input) {
    validateSchedule(input);
    var ids = db.queryForList("""
        INSERT INTO product_advertisement (product_id, advertised_price, starts_at, ends_at)
        SELECT id, ?, ?, ? FROM product WHERE id = ? AND active
        RETURNING id
        """, Long.class, input.advertisedPrice().longValueExact(), input.startsAt(), input.endsAt(), input.productId());
    if (ids.isEmpty()) throw ApiException.bad("Vui lòng chọn sản phẩm đang hiển thị");
    return get(ids.get(0));
  }

  @PutMapping("/api/admin/advertisements/{id}")
  @Transactional
  public AdminAd update(@PathVariable long id, @Valid @RequestBody Input input) {
    validateSchedule(input);
    int updated = db.update("""
        UPDATE product_advertisement a
        SET product_id = p.id, advertised_price = ?, starts_at = ?, ends_at = ?
        FROM product p
        WHERE a.id = ? AND p.id = ? AND (p.active OR p.id = a.product_id)
        """, input.advertisedPrice().longValueExact(), input.startsAt(), input.endsAt(), id, input.productId());
    if (updated == 0) {
      get(id);
      throw ApiException.bad("Vui lòng chọn sản phẩm đang hiển thị");
    }
    return get(id);
  }

  private AdminAd get(long id) {
    return db.query(ADMIN_SELECT + " WHERE a.id = ?", ADMIN_MAPPER, id)
        .stream().findFirst().orElseThrow(ApiException::missing);
  }

  private static void validateSchedule(Input input) {
    if (!input.endsAt().isAfter(input.startsAt())) {
      throw ApiException.bad("Giờ kết thúc phải sau giờ bắt đầu");
    }
  }
}
