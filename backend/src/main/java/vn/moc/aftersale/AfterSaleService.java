package vn.moc.aftersale;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.order.OrderRepository;

@Service
public class AfterSaleService {
  public record ReviewProduct(long productId, String productName) {}

  private final JdbcTemplate db;
  private final OrderRepository orders;
  public AfterSaleService(JdbcTemplate db, OrderRepository orders) {
    this.db=db; this.orders=orders;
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
    data.put("reviews",db.queryForList("SELECT product_id,rating,content FROM verified_order_review WHERE order_id=?",id));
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
    return db.query("""
      WITH completed_lines AS (
        SELECT l.* FROM order_exchange_line l
        JOIN order_exchange x ON x.id=l.exchange_id
        WHERE x.order_id=? AND x.status='COMPLETED'
      ), product_quantities AS (
        SELECT product_id,product_name,quantity,NULL::bigint AS exchange_id
        FROM order_item WHERE order_id=?
        UNION ALL
        SELECT product_id,product_name,-quantity,exchange_id FROM completed_lines
        UNION ALL
        SELECT COALESCE(replacement_product_id,product_id),COALESCE(replacement_product_name,product_name),quantity,exchange_id
        FROM completed_lines
        UNION ALL
        SELECT second_replacement_product_id,second_replacement_product_name,quantity,exchange_id
        FROM completed_lines WHERE second_replacement_product_id IS NOT NULL
      )
      SELECT product_id,
        (ARRAY_AGG(product_name ORDER BY exchange_id DESC NULLS LAST,product_name) FILTER (WHERE quantity>0))[1] AS product_name
      FROM product_quantities GROUP BY product_id HAVING SUM(quantity)>0 ORDER BY product_id
      """, (rs, n) -> new ReviewProduct(rs.getLong("product_id"), rs.getString("product_name")), orderId, orderId);
  }

  @Transactional
  public void review(long id,long productId,CurrentUser user,int rating,String content) {
    orders.lockOrder(id); owner(id,user); deliveredOrder(id);
    if(rating<1||rating>5) throw ApiException.bad("Số sao phải từ 1 đến 5");
    String note=text(content,2000);
    if (hasLegacyReturn(id)) throw ApiException.bad("Đơn không đủ điều kiện đánh giá");
    var old=db.queryForList("SELECT rating,content FROM verified_order_review WHERE order_id=? AND product_id=?",id,productId);
    if(!old.isEmpty()) {
      if(((Number)old.get(0).get("rating")).intValue()==rating&&note.equals(old.get(0).get("content"))) return;
      throw ApiException.bad("Bạn đã đánh giá sản phẩm trong đơn này");
    }
    if (reviewProducts(id).stream().noneMatch(product -> product.productId() == productId))
      throw ApiException.bad("Chỉ có thể đánh giá sản phẩm đã nhận trong đơn này");
    db.update("INSERT INTO verified_order_review(order_id,product_id,user_id,rating,content) VALUES(?,?,?,?,?)",id,productId,user.id(),rating,note);
  }
  public List<Map<String,Object>> reviews(long productId,int page) {
    checkPage(page);
    return db.queryForList("SELECT rating,content,created_at FROM verified_order_review WHERE product_id=? AND visible ORDER BY created_at DESC,order_id DESC LIMIT 25 OFFSET ?",productId,page*25);
  }
  private void checkPage(int page) {
    if(page<0||page>100000) throw ApiException.bad("Trang không hợp lệ");
  }
}
