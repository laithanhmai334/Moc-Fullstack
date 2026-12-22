package vn.moc.catalogimport;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.catalog.ProductPricing;
import vn.moc.common.ApiException;

@Service
public class DraftPublishService {
  private final vn.moc.catalog.ProductDescription descriptions;
  private final JdbcTemplate db;
  private final ObjectMapper mapper;
  private final DraftPayloadValidator validator;
  public DraftPublishService(JdbcTemplate db,ObjectMapper mapper,DraftPayloadValidator validator, vn.moc.catalog.ProductDescription descriptions) {
    this.descriptions=descriptions;
    this.db=db; this.mapper=mapper; this.validator=validator;
  }
  public record Result(long draftId,long productId,boolean alreadyImported) {}
  private record Row(String status,Long productId,String payload) {}

  @Transactional
  public ImportModels.Draft edit(long id, JsonNode patch) {
    if (!patch.isObject()) throw ApiException.bad("Dữ liệu sửa phải là JSON object");
    var allowed=Set.of("sku","name","description","category_id","category_name",
        "skins","needs_text","ingredients","bottle","price_vnd","list_price_vnd","cost_price_vnd",
        "discount_percent","stock","image_url","description_format");
    patch.fieldNames().forEachRemaining(k -> {
      if (!allowed.contains(k)) throw ApiException.bad("Không được sửa trường: "+k);
    });
    Row row=db.query("SELECT status,product_id,payload FROM product_import_item WHERE id=? FOR UPDATE",
        (rs,n)->new Row(rs.getString(1),rs.getObject(2,Long.class),rs.getString(3)),id)
        .stream().findFirst().orElseThrow(ApiException::missing);
    if (!"DRAFT".equals(row.status()) || row.productId()!=null)
      throw ApiException.bad("Chỉ được sửa bản DRAFT chưa tạo sản phẩm");
    try {
      JsonNode node=mapper.readTree(row.payload());
      if(node.isTextual()) node=mapper.readTree(node.asText());
      var merged=(com.fasterxml.jackson.databind.node.ObjectNode)node;
      patch.fields().forEachRemaining(entry -> {
        String k=entry.getKey(); JsonNode v=entry.getValue();
        if (Set.of("category_id","price_vnd","list_price_vnd","cost_price_vnd","discount_percent","stock").contains(k)) {
          long min=Set.of("stock","cost_price_vnd","discount_percent").contains(k)?0:1;
          long max=switch(k) {
            case "category_id" -> Long.MAX_VALUE;
            case "discount_percent" -> 99;
            case "stock" -> 1000000;
            default -> 100000000;
          };
          if(!v.isNull() && (!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<min || v.longValue()>max))
            throw ApiException.bad("Giá trị không hợp lệ: "+k);
        } else {
          int max=k.equals("ingredients")?100000:k.equals("description")?20000:k.equals("image_url")?2000:
              k.equals("name")?150:k.equals("sku")?50:k.equals("skins")?200:k.equals("needs_text")?300:100;
          if(!v.isNull() && (!v.isTextual() || v.asText().length()>max))
            throw ApiException.bad("Giá trị quá dài hoặc sai kiểu: "+k);
        }
        merged.set(k,v);
      });
      merged.put("active",false);
      db.update("UPDATE product_import_item SET payload=CAST(? AS JSONB) WHERE id=?",mapper.writeValueAsString(merged),id);
    } catch(com.fasterxml.jackson.core.JsonProcessingException ex) {
      throw ApiException.bad("Không đọc được dữ liệu bản nháp");
    }
    return new ImportRepository(db,mapper).draft(id);
  }

  @Transactional
  public Result publish(long id, boolean active) {
    Row row=db.query("SELECT status,product_id,payload FROM product_import_item WHERE id=? FOR UPDATE",
        (rs,n)->new Row(rs.getString(1),rs.getObject(2,Long.class),rs.getString(3)),id)
        .stream().findFirst().orElseThrow(ApiException::missing);
    if ("IMPORTED".equals(row.status()) && row.productId()!=null)
      return new Result(id,row.productId(),true);
    if (!"DRAFT".equals(row.status()) || row.productId()!=null)
      throw ApiException.bad("Trạng thái bản nháp không hợp lệ");
    JsonNode p;
    try { p=mapper.readTree(row.payload()); if(p.isTextual()) p=mapper.readTree(p.asText()); }
    catch(Exception ex) { throw ApiException.bad("Không đọc được dữ liệu bản nháp"); }
    var errors=validator.errors(p);
    if(!errors.isEmpty()) throw ApiException.bad("Bản nháp #"+id+": "+String.join("; ",errors));
    List<Long> categories;
    if(p.path("category_id").isIntegralNumber() && p.path("category_id").canConvertToLong()
        && p.path("category_id").longValue()>0)
      categories=db.queryForList("SELECT id FROM category WHERE id=? AND active=TRUE FOR SHARE",Long.class,p.path("category_id").longValue());
    else categories=db.queryForList("SELECT id FROM category WHERE name=? AND active=TRUE FOR SHARE",Long.class,p.path("category_name").asText());
    if(categories.size()!=1) throw ApiException.bad("Danh mục không tồn tại hoặc đã bị tắt");
    var description=descriptions.normalize(p.path("description").asText(),p.path("description_format").asText("plain"));
    long listPrice=p.path("list_price_vnd").asLong(p.path("price_vnd").asLong());
    long costPrice=p.path("cost_price_vnd").asLong(ProductPricing.defaultCost(listPrice));
    String imageUrl = p.path("image_url").asText("");
    long product;
    try {
      product=Objects.requireNonNull(db.queryForObject(
          "INSERT INTO product(sku,name,category_id,description,list_price,cost_price,discount_percent,stock,skins,needs,ingredients,bottle,active,image_url,description_format) "
          +"VALUES(?,?,?,?,?,?,?,0,?,?,?,?,?,?,?) RETURNING id",Long.class,
          p.path("sku").asText(),p.path("name").asText(),categories.get(0),description.text(),
          listPrice,costPrice,p.path("discount_percent").asInt(0),p.path("skins").asText(),
          p.path("needs_text").asText(),p.path("ingredients").asText(),p.path("bottle").asText(),active,imageUrl.isBlank() ? null : imageUrl,description.format()));
    } catch(DuplicateKeyException ex) {
      throw new ApiException(HttpStatus.CONFLICT,"SKU đã tồn tại. Chưa chuyển bản nháp thành sản phẩm.");
    }
    db.update("UPDATE product_import_item SET status='IMPORTED',product_id=? WHERE id=?",product,id);
    return new Result(id,product,false);
  }
}
