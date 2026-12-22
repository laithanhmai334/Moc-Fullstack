package vn.moc.catalog;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.time.OffsetDateTime;

public record Product(long id,String sku,String name,long categoryId,String category,
 String description,long price,int stock,String skins,String ingredients,
 String bottle,boolean active,String imageUrl,String descriptionFormat,
 List<String> galleryImageUrls, ReviewSummary reviewSummary,
 @JsonInclude(JsonInclude.Include.NON_NULL) Supplier supplier,
 @JsonInclude(JsonInclude.Include.NON_NULL) Long costPrice, long listPrice, int discountPercent,
 OffsetDateTime discountStartsAt, OffsetDateTime discountEndsAt) {
  public record ReviewSummary(long count, Double average) {}
}
