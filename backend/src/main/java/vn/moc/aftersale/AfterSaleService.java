package vn.moc.aftersale;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.OrderRepository;

@Service
public class AfterSaleService {
  public record ReviewProduct(long productId, String productName) {}
  public record CustomerReview(long product_id, int rating, String content, boolean visible) {}
  public record VerifiedReview(int rating, String content, OffsetDateTime created_at, String reviewer_name) {}
  public record ReviewEligibility(@JsonInclude(JsonInclude.Include.ALWAYS) Long orderId) {}

  private static final Pattern REVIEWER_NAME = Pattern.compile("(?:^|\\p{javaWhitespace})(\\p{L}[\\p{L}\\p{M}'’\\-]*)\\p{javaWhitespace}*$");

  private static final String PRODUCT_QUANTITIES = """
      , completed_lines AS (
        SELECT x.order_id,l.* FROM order_exchange_line l
        JOIN order_exchange x ON x.id=l.exchange_id
        JOIN review_orders o ON o.id=x.order_id
        WHERE x.status='COMPLETED'
      ), product_quantities AS (
        SELECT i.order_id,i.product_id,i.product_name,i.quantity,NULL::bigint AS exchange_id
        FROM order_item i JOIN review_orders o ON o.id=i.order_id
        UNION ALL
        SELECT order_id,product_id,product_name,-quantity,exchange_id FROM completed_lines
        UNION ALL
        SELECT order_id,COALESCE(replacement_product_id,product_id),COALESCE(replacement_product_name,product_name),
          COALESCE(replacement_quantity,quantity),exchange_id
        FROM completed_lines WHERE replacement_quantity IS DISTINCT FROM 0
        UNION ALL
        SELECT order_id,second_replacement_product_id,second_replacement_product_name,quantity,exchange_id
        FROM completed_lines WHERE second_replacement_product_id IS NOT NULL
      )
      """;

  private final JdbcTemplate db;
  private final OrderRepository orders;
  private final ReviewModeration moderation;
  private final TransactionTemplate transactions;
  public AfterSaleService(JdbcTemplate db, OrderRepository orders, ReviewModeration moderation,
      TransactionTemplate transactions) {
    this.db=db; this.orders=orders; this.moderation=moderation; this.transactions=transactions;
  }
  private void owner(long id, CurrentUser user) {
    if(user==null) throw ApiException.missing();
    orders.get(id,user.id());
  }
  public Map<String,Object> read(long id, CurrentUser user) {
    owner(id,user);
    return state(id);
  }
  private Map<String,Object> state(long id) {
    var data=new LinkedHashMap<String,Object>();
    var order = orders.get(id, null);
    data.put("order", order);
    data.put("reviews", db.query("SELECT product_id,rating,content,visible FROM verified_order_review WHERE order_id=?",
        (rs, n) -> new CustomerReview(rs.getLong("product_id"), rs.getInt("rating"),
            rs.getString("content"), rs.getBoolean("visible")), id));
    data.put("reviewProducts", "DELIVERED".equals(order.status()) && !hasLegacyReturn(id)
        ? reviewProducts(id) : List.of());
    return data;
  }
  private boolean hasLegacyReturn(long id) {
    return Boolean.TRUE.equals(db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM order_return WHERE order_id=? AND status<>'REJECTED')", Boolean.class, id));
  }

  private void deliveredOrder(long id) {
    if(db.queryForObject("SELECT COUNT(*) FROM shop_order WHERE id=? AND status='DELIVERED'",Integer.class,id)!=1)
      throw ApiException.bad("Đơn hàng chưa được giao");
  }
  private String text(String value,int max) {
    String result=value==null?"":value.trim();
    if(result.isBlank()||result.length()>max) throw ApiException.bad("Nội dung phải có từ 1 đến "+max+" ký tự");
    return result;
  }
  private List<ReviewProduct> reviewProducts(long orderId) {
    return db.query("WITH review_orders AS (SELECT id FROM shop_order WHERE id=?)" + PRODUCT_QUANTITIES + """
      SELECT product_id,
        (ARRAY_AGG(product_name ORDER BY exchange_id DESC NULLS LAST,product_name) FILTER (WHERE quantity>0))[1] AS product_name
      FROM product_quantities GROUP BY product_id HAVING SUM(quantity)>0 ORDER BY product_id
      """, (rs, n) -> new ReviewProduct(rs.getLong("product_id"), rs.getString("product_name")), orderId);
  }

  public ReviewEligibility reviewEligibility(long productId, CurrentUser user) {
    if (user == null) throw ApiException.missing();
    var eligible = db.queryForList("""
        WITH review_orders AS (
          SELECT o.id FROM shop_order o
          WHERE o.user_id=? AND o.status='DELIVERED'
            AND NOT EXISTS (SELECT 1 FROM order_return r WHERE r.order_id=o.id AND r.status<>'REJECTED')
            AND NOT EXISTS (SELECT 1 FROM verified_order_review r WHERE r.order_id=o.id AND r.product_id=?)
        )
        """ + PRODUCT_QUANTITIES + """
        SELECT order_id FROM product_quantities
        WHERE product_id=? GROUP BY order_id HAVING SUM(quantity)>0
        ORDER BY order_id DESC LIMIT 1
        """, Long.class, user.id(), productId, productId);
    return new ReviewEligibility(eligible.isEmpty() ? null : eligible.get(0));
  }

  public void review(long id,long productId,CurrentUser user,int rating,String content) {
    if(rating<1||rating>5) throw ApiException.bad("Số sao phải từ 1 đến 5");
    String note=text(content,2000);
    if (!needsReviewInsert(id, productId, user, rating, note)) return;
    var moderationDecision = moderation.assess(note);
    boolean visible = moderationDecision == ReviewModeration.Decision.AUTO_APPROVED;
    transactions.executeWithoutResult(status -> {
      orders.lockOrder(id);
      if (needsReviewInsert(id, productId, user, rating, note)) {
        db.update("""
            INSERT INTO verified_order_review(order_id,product_id,user_id,rating,content,visible,moderation_status)
            VALUES(?,?,?,?,?,?,?)
            """, id, productId, user.id(), rating, note, visible, moderationDecision.name());
      }
    });
  }

  private boolean needsReviewInsert(long id, long productId, CurrentUser user, int rating, String note) {
    owner(id,user); deliveredOrder(id);
    if (hasLegacyReturn(id)) throw ApiException.bad("Đơn không đủ điều kiện đánh giá");
    var old=db.queryForList("SELECT rating,content FROM verified_order_review WHERE order_id=? AND product_id=?",id,productId);
    if(!old.isEmpty()) {
      if(((Number)old.get(0).get("rating")).intValue()==rating&&note.equals(old.get(0).get("content"))) return false;
      throw ApiException.bad("Bạn đã đánh giá sản phẩm trong đơn này");
    }
    if (reviewProducts(id).stream().noneMatch(product -> product.productId() == productId))
      throw ApiException.bad("Chỉ có thể đánh giá sản phẩm đã nhận trong đơn này");
    return true;
  }
  public List<VerifiedReview> reviews(long productId, int page) {
    checkPage(page);
    return db.query("""
        SELECT review.rating, review.content, review.created_at, author.name
        FROM verified_order_review review
        JOIN app_user author ON author.id = review.user_id
        WHERE review.product_id = ? AND review.visible
        ORDER BY review.created_at DESC, review.order_id DESC
        LIMIT 25 OFFSET ?
        """, (rs, n) -> {
          var name = REVIEWER_NAME.matcher(rs.getString("name"));
          return new VerifiedReview(rs.getInt("rating"), rs.getString("content"),
              rs.getObject("created_at", OffsetDateTime.class), name.find() ? name.group(1) : null);
        }, productId, page * 25);
  }
  private void checkPage(int page) {
    if(page<0||page>100000) throw ApiException.bad("Trang không hợp lệ");
  }
}
