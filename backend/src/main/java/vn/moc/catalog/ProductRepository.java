package vn.moc.catalog;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import vn.moc.common.ApiException;
@Repository
public class ProductRepository {
 private final JdbcTemplate db;
 private final ProductDescription descriptions;
  public ProductRepository(
    JdbcTemplate db,
    ProductDescription descriptions
  ) {
    this.db = db;
    this.descriptions = descriptions;
  }
 private static final String PRODUCT_TABLE = " FROM product p JOIN category c ON c.id=p.category_id";
 private static final String PRODUCT_FIELDS = "SELECT p.*, selling_price(p) AS sale_price, sellable(p.id,p.stock) AS available_stock, c.name AS category_name";
 private static final String SELECT_PRODUCT = PRODUCT_FIELDS + PRODUCT_TABLE;
 private static final String SELECT_ADMIN_PRODUCT = "SELECT p.*, selling_price(p) AS sale_price, p.stock AS available_stock,c.name AS category_name,s.name AS supplier_name"
     + PRODUCT_TABLE + " JOIN supplier s ON s.id=p.supplier_id";
 private static final String REVIEW_FIELDS = ", reviews.review_count, reviews.review_average";
 private static final String REVIEW_JOIN = """
       LEFT JOIN LATERAL (
         SELECT COUNT(*) AS review_count, AVG(rating)::double precision AS review_average
         FROM verified_order_review WHERE product_id=p.id AND visible
       ) reviews ON TRUE
      """;
 private static final String SELECT_PUBLIC_PRODUCT = PRODUCT_FIELDS + REVIEW_FIELDS + PRODUCT_TABLE + REVIEW_JOIN;

 private static Product mapProduct(ResultSet r, Product.ReviewSummary reviews, Supplier supplier) throws SQLException {
  return new Product(
    r.getLong("id"),
    r.getString("sku"),
    r.getString("name"),
    r.getLong("category_id"),
    r.getString("category_name"),
    r.getString("description"),
    r.getLong("sale_price"),
    r.getInt("available_stock"),
    r.getString("skins"),
    r.getString("ingredients"),
    r.getString("bottle"),
    r.getBoolean("active"),
    r.getString("image_url"),
    r.getString("description_format"),
    gallery(r),
    reviews,
    supplier,
    supplier == null ? null : r.getLong("cost_price"),
    r.getLong("list_price"),
    supplier == null && r.getLong("sale_price") == r.getLong("list_price") ? 0 : r.getInt("discount_percent"),
    supplier == null ? null : r.getObject("discount_starts_at", OffsetDateTime.class),
    supplier == null ? null : r.getObject("discount_ends_at", OffsetDateTime.class)
  );
 }

 private final RowMapper<Product> mapper = (r, n) -> mapProduct(r, null, null);
 private final RowMapper<Product> adminMapper = (r, n) -> mapProduct(r, null,
     new Supplier(r.getLong("supplier_id"), r.getString("supplier_name")));
 private final RowMapper<Product> publicMapper = (r, n) -> mapProduct(r, reviewSummary(r), null);

 private static Product.ReviewSummary reviewSummary(ResultSet row) throws SQLException {
   return new Product.ReviewSummary(row.getLong("review_count"), row.getObject("review_average", Double.class));
 }

 private static List<String> gallery(ResultSet row) throws SQLException {
   var urls = row.getArray("gallery_image_urls");
   if (urls == null) return null;
   try {
     return Arrays.stream((Object[]) urls.getArray()).map(String.class::cast).toList();
   } finally {
     urls.free();
   }
 }
 public List<Product> all(boolean admin) {
   return admin ? db.query(SELECT_ADMIN_PRODUCT + " ORDER BY p.id", adminMapper)
       : db.query(SELECT_PRODUCT + " WHERE p.active=TRUE ORDER BY p.id", mapper);
 }
 public List<Supplier> suppliers() {
   return db.query("SELECT id,name FROM supplier ORDER BY name,id",
       (row, n) -> new Supplier(row.getLong("id"), row.getString("name")));
 }
 public String suggestSku(long categoryId) {
   validateCategory(categoryId);
   String prefix = db.queryForList("""
       SELECT split_part(UPPER(sku), '-', 2) AS code
       FROM product WHERE category_id=? AND UPPER(sku) ~ '^MOC-[A-Z0-9]+-[0-9]+$'
       GROUP BY code ORDER BY COUNT(*) DESC, code LIMIT 1
       """, String.class, categoryId).stream().findFirst().orElse("C" + categoryId);
   prefix = "MOC-" + prefix + "-";
   var max = db.queryForObject("""
       SELECT COALESCE(MAX(CAST(SUBSTRING(sku, ?) AS NUMERIC)), 0)
       FROM (
         SELECT sku FROM product
         UNION ALL
         SELECT payload->>'sku' FROM product_import_item WHERE status='DRAFT'
       ) codes WHERE UPPER(sku) ~ ?
       """, java.math.BigDecimal.class, prefix.length() + 1, "^" + prefix + "[0-9]+$");
   String sequence = max.toBigIntegerExact().add(BigInteger.ONE).toString();
   sequence = "0".repeat(Math.max(0, 3 - sequence.length())) + sequence;
   if (prefix.length() + sequence.length() > 50)
     throw ApiException.bad("Không thể gợi ý SKU cho danh mục này");
   return prefix + sequence;
 }
 public record SearchResult<T>(List<T> items, int total) {}
 public record Card(long id, String sku, String name, String category, String description,
     long price, int stock, String bottle, String imageUrl, List<String> galleryImageUrls,
     Product.ReviewSummary reviewSummary, long listPrice, int discountPercent) {}

 public SearchResult<Product> search(String keyword, Long categoryId, String skin, String sort, int page, int size) {
   return search(keyword, categoryId, skin, sort, page, size, SELECT_PUBLIC_PRODUCT, publicMapper);
 }

 public SearchResult<Card> searchCards(String keyword, Long categoryId, String skin, String sort, int page, int size) {
   return search(keyword, categoryId, skin, sort, page, size, """
       SELECT p.id,p.sku,p.name,c.name AS category,p.description,p.description_format,selling_price(p) AS price,sellable(p.id,p.stock) AS stock,p.bottle,p.image_url,p.gallery_image_urls,
              p.list_price,CASE WHEN selling_price(p) < p.list_price THEN p.discount_percent ELSE 0 END AS discount_percent
       """ + REVIEW_FIELDS + PRODUCT_TABLE + REVIEW_JOIN, (row, index) -> {
     String description = row.getString("description");
     if ("html".equals(row.getString("description_format"))) description = org.jsoup.Jsoup.parseBodyFragment(description).text();
     if (description.length() > 160) description = description.substring(0, 160) + "…";
     return new Card(row.getLong("id"), row.getString("sku"), row.getString("name"), row.getString("category"),
         description, row.getLong("price"), row.getInt("stock"), row.getString("bottle"), row.getString("image_url"),
         gallery(row), reviewSummary(row), row.getLong("list_price"), row.getInt("discount_percent"));
   });
 }

 private <T> SearchResult<T> search(String keyword, Long categoryId, String skin, String sort, int page, int size,
     String select, RowMapper<T> rowMapper) {
   String order = switch (sort) {
     case "default" -> "p.id";
     case "price_asc" -> "selling_price(p) ASC, p.id";
     case "price_desc" -> "selling_price(p) DESC, p.id";
     case "name_asc" -> "LOWER(p.name), p.id";
     default -> throw ApiException.bad("Kiểu sắp xếp không hợp lệ");
   };
   StringBuilder filter = new StringBuilder(" WHERE p.active=TRUE");
   var args = new ArrayList<Object>();
   if (categoryId != null) {
     filter.append(" AND p.category_id=?");
     args.add(categoryId);
   }
   if (!skin.isEmpty()) {
     filter.append("""
          AND EXISTS (SELECT 1 FROM unnest(string_to_array(p.skins, ',')) AS skin(label)
            WHERE LOWER(BTRIM(skin.label)) = LOWER(?))
         """);
     args.add(skin);
   }
   if (!keyword.isEmpty()) {
     filter.append(" AND LOWER(p.name) LIKE LOWER(?) ESCAPE '!'");
     args.add("%" + keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
   }
   int total = db.queryForObject("SELECT COUNT(*) FROM product p" + filter, Integer.class, args.toArray());
   long offset = (long) page * size;
   if (offset >= total) return new SearchResult<>(List.of(), total);
   args.add(size);
   args.add(offset);
   return new SearchResult<>(db.query(select + filter + " ORDER BY " + order + " LIMIT ? OFFSET ?",
       rowMapper, args.toArray()), total);
 }

 public record Availability(long id, String name, long price, int stock) {}

 public List<Availability> available(List<Long> ids) {
   return available(ids, false);
 }

 public List<Availability> available(List<Long> ids, boolean lock) {
   return db.query("SELECT id,name,selling_price(product),sellable(id,stock) FROM product WHERE active=TRUE AND id IN ("
       + String.join(",", Collections.nCopies(ids.size(), "?")) + ") ORDER BY id" + (lock ? " FOR UPDATE" : ""),
       (row, n) -> new Availability(row.getLong(1), row.getString(2), row.getLong(3), row.getInt(4)),
       ids.toArray());
 }
 public int activateAll(){return db.update("UPDATE product SET active=TRUE WHERE active=FALSE");}
 public Product get(long id){return db.query(SELECT_ADMIN_PRODUCT+" WHERE p.id=?",adminMapper,id).stream().findFirst().orElseThrow(ApiException::missing);}
 public Product getPublic(long id) {
   return db.query(SELECT_PUBLIC_PRODUCT + " WHERE p.id=? AND p.active=TRUE", publicMapper, id)
       .stream().findFirst().orElseThrow(ApiException::missing);
 }
 public Product lock(long id){
  if(db.query("SELECT id FROM product WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),id).isEmpty()) throw ApiException.missing();
  return get(id);
 }
 public Product create(ProductInput p){
  validateCategory(p.categoryId());var description = descriptions.normalize(p.description(), p.descriptionFormat());String image=checkedImage(p.imageUrl());
  validateSupplier(p.supplierId());
  validateDiscount(p);
  Long listPrice = p.listPrice() == null ? p.price() : p.listPrice();
  if(listPrice==null)throw ApiException.bad("Vui lòng nhập giá niêm yết");
  long costPrice = p.costPrice() == null ? ProductPricing.defaultCost(listPrice) : p.costPrice();
  if(image==null)throw ApiException.bad("Vui lòng chọn ảnh sản phẩm");
   db.update("""
    INSERT INTO product (
        sku, name, category_id, description, list_price, cost_price, discount_percent, discount_starts_at, discount_ends_at, stock,
        skins, ingredients, bottle, active, image_url, description_format, gallery_image_urls, supplier_id
    )
    VALUES (?, ?, ?, ?, ?, ?, COALESCE(?, 0), ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, COALESCE(?, 1))
    """,
     p.sku(), p.name(), p.categoryId(), description.text(),
     listPrice, costPrice, p.discountPercent(), p.discountStartsAt(), p.discountEndsAt(), p.skins(), p.ingredients(),
     p.bottle() == null ? "green" : p.bottle(), p.active(), image, description.format(),
     checkedGallery(p.galleryImageUrls()), p.supplierId());
  return db.query(SELECT_ADMIN_PRODUCT+" WHERE p.sku=?",adminMapper,p.sku()).stream().findFirst().orElseThrow(ApiException::missing);
 }
 private record Pricing(long list, long discount, long sale, long cost, OffsetDateTime start, OffsetDateTime end) {}
 private Pricing pricing(long id) {
  return db.query("SELECT list_price,discount_percent,selling_price(product),cost_price,discount_starts_at,discount_ends_at FROM product WHERE id=? FOR UPDATE",
      (r,n)->new Pricing(r.getLong(1),r.getLong(2),r.getLong(3),r.getLong(4),
          r.getObject(5,OffsetDateTime.class),r.getObject(6,OffsetDateTime.class)),id)
      .stream().findFirst().orElseThrow(ApiException::missing);
 }
 private static void change(List<String> lines,String label,long before,long after,String unit) {
  if(before!=after) lines.add(label + " " + String.format(java.util.Locale.GERMANY,"%,d%s → %,d%s",before,unit,after,unit));
 }
 public Product updateWithHistory(long id, ProductInput input, long actor) {
  var old = pricing(id);
  var product = update(id,input);
  var now = pricing(id);
  var lines = new java.util.ArrayList<String>();
  change(lines,"Niêm yết",old.list(),now.list(),"₫");
  change(lines,"Giảm",old.discount(),now.discount(),"%");
  change(lines,"Giá bán",old.sale(),now.sale(),"₫");
  change(lines,"Giá vốn",old.cost(),now.cost(),"₫");
  if(!java.util.Objects.equals(old.start(),now.start()) || !java.util.Objects.equals(old.end(),now.end()))
    lines.add(now.start()==null ? "Bỏ lịch giảm giá" : "Lịch giảm giá " + now.start() + " → " + now.end());
  if(!lines.isEmpty()) vn.moc.admin.StaffActivity.log(db,actor,"PRICE",id,
      product.sku()+" · "+product.name()+" · "+String.join(" · ",lines));
  return product;
 }
 public Product update(long id,ProductInput p){
  validateCategory(p.categoryId());var description=descriptions.normalize(p.description(),p.descriptionFormat());String image=checkedImage(p.imageUrl());
  validateSupplier(p.supplierId());
  validateDiscount(p);
  Long legacyPrice = p.listPrice() == null ? p.price() : null;
  // Missing/blank imageUrl preserves the persisted image on partial client upgrades.
   int updated = db.update("""
    UPDATE product
    SET sku = ?, name = ?, category_id = ?, description = ?,
        list_price = COALESCE(?, CASE WHEN ? <> selling_price(product) THEN CAST(? AS BIGINT) END, list_price),
        cost_price = COALESCE(?, cost_price),
        discount_percent = COALESCE(?, CASE WHEN ? <> selling_price(product) THEN 0 END, discount_percent),
        discount_starts_at = CASE WHEN ? OR ? <> selling_price(product) THEN ? ELSE discount_starts_at END,
        discount_ends_at = CASE WHEN ? OR ? <> selling_price(product) THEN ? ELSE discount_ends_at END,
        skins = ?, ingredients = ?,
        bottle = COALESCE(?, bottle), active = ?, image_url = COALESCE(?, image_url),
        description_format = ?,
        gallery_image_urls = COALESCE(?, gallery_image_urls),
        supplier_id = COALESCE(?, supplier_id)
    WHERE id = ?
    """,
     p.sku(), p.name(), p.categoryId(), description.text(),
     p.listPrice(), legacyPrice, legacyPrice, p.costPrice(), p.discountPercent(), legacyPrice,
     p.discountPercent()!=null, legacyPrice, p.discountStartsAt(), p.discountPercent()!=null, legacyPrice, p.discountEndsAt(),
     p.skins(), p.ingredients(),
     p.bottle(), p.active(), image, description.format(), checkedGallery(p.galleryImageUrls()), p.supplierId(), id);
  if(updated==0)throw ApiException.missing();return get(id);
 }

 private static void validateDiscount(ProductInput p) {
  if (p.discountStartsAt()==null && p.discountEndsAt()==null) return;
  if (p.discountPercent()==null || p.discountPercent()==0)
    throw ApiException.bad("Nhập mức giảm giá để đặt lịch");
  if (p.discountStartsAt()==null || p.discountEndsAt()==null || !p.discountEndsAt().isAfter(p.discountStartsAt()))
    throw ApiException.bad("Cần nhập đủ lịch giảm giá và giờ kết thúc phải sau giờ bắt đầu");
 }
 private void validateCategory(long id){Integer count=db.queryForObject("SELECT COUNT(*) FROM category WHERE id=?",Integer.class,id);if(count==null||count==0)throw ApiException.bad("Danh mục không tồn tại");}
 private void validateSupplier(Long id) {
   if (id != null && !Boolean.TRUE.equals(
       db.queryForObject("SELECT EXISTS (SELECT 1 FROM supplier WHERE id=?)", Boolean.class, id)))
     throw ApiException.bad("Nhà cung cấp không tồn tại");
 }
 private SqlArrayValue checkedGallery(List<String> urls) {
   if (urls == null) return null;
   var checked = new ArrayList<String>();
   for (var url : urls) {
     var image = checkedImage(url);
     if (image == null) throw ApiException.bad("Đường dẫn ảnh bộ sưu tập không hợp lệ");
     if (!checked.contains(image)) checked.add(image);
   }
   return new SqlArrayValue("text", checked.toArray());
 }
 private String checkedImage(String url){
  if(url==null||url.isBlank())return null;url=url.trim();
  if(url.length()>2000 || url.contains("..") || url.contains("\\") || url.chars().anyMatch(Character::isISOControl)
    || !(url.startsWith("/images/")||url.matches("/api/product-images/[0-9a-f-]{36}\\.png")||url.startsWith("https://")))
    throw ApiException.bad("Đường dẫn ảnh không hợp lệ");
  return url;
 }
}
