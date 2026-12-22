package vn.moc.catalogimport;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class DraftPayloadValidator {
  public List<String> errors(JsonNode p) {
    var e = new ArrayList<String>();
    text(p,"sku",50,e); text(p,"name",150,e); text(p,"description",20000,e);
    text(p,"skins",200,e); text(p,"needs_text",300,e);
    text(p,"ingredients",100000,e); text(p,"bottle",20,e);
    number(p, p.hasNonNull("list_price_vnd") ? "list_price_vnd" : "price_vnd", 1, 100000000, e);
    if (p.hasNonNull("cost_price_vnd")) number(p,"cost_price_vnd",0,100000000,e);
    if (p.hasNonNull("discount_percent")) number(p,"discount_percent",0,99,e);
    number(p,"stock",0,1000000,e);
    if (!Set.of("green","amber","cream","sun").contains(p.path("bottle").asText()))
      e.add("bottle phải là green, amber, cream hoặc sun");
    var id=p.path("category_id");
    if (!(id.isIntegralNumber() && id.canConvertToLong() && id.longValue()>0))
      text(p,"category_name",100,e);
    var imageNode = p.path("image_url");
    String image = imageNode.asText("");
    boolean optionalImage = ImportModels.CSV_SOURCE.equals(p.path("source").asText());
    boolean missingImage = imageNode.isMissingNode() || imageNode.isNull()
        || (imageNode.isTextual() && image.isBlank() && image.length() <= 2000);
    if (!optionalImage || !missingImage) {
      text(p,"image_url",2000,e);
      if (!(image.startsWith("/images/") && !image.contains("..")) && !image.startsWith("https://") && !image.matches("/api/product-images/[0-9a-f-]{36}\\.png"))
        e.add("image_url phải là /images/..., /api/product-images/UUID.png hoặc URL HTTPS");
    }
    return e;
  }
  private void text(JsonNode p,String k,int max,List<String> e) {
    var v=p.path(k);
    if (!v.isTextual() || v.asText().isBlank() || v.asText().length()>max)
      e.add(k+" bắt buộc, chuỗi từ 1 đến "+max+" ký tự");
  }
  private void number(JsonNode p,String k,long min,long max,List<String> e) {
    var v=p.path(k);
    if (!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<min || v.longValue()>max)
      e.add(k+" phải là số nguyên từ "+min+" đến "+max);
  }
}
