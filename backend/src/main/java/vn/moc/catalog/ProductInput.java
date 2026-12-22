package vn.moc.catalog;
import java.util.List;
import java.time.OffsetDateTime;
import jakarta.validation.constraints.*;
public record ProductInput(
 @NotBlank @Size(max=50) String sku,
 @NotBlank @Size(max=150) String name,
 @Min(1) long categoryId,
 @NotBlank @Size(max=20000) String description,
 @Min(1) @Max(100000000) Long price,
 @Min(0) @Max(1000000) Integer stock,
 @NotBlank @Size(max=200) String skins,
 @NotBlank @Size(max=100000) String ingredients,
 @Pattern(regexp="green|amber|cream|sun") String bottle,
 boolean active,
 @Size(max=2000) String imageUrl,
 @Pattern(regexp="plain|html") String descriptionFormat,
 @Size(max=7) List<@NotBlank @Size(max=2000) String> galleryImageUrls,
 @Positive Long supplierId,
 @Min(0) @Max(100000000) Long costPrice,
 @Min(1) @Max(100000000) Long listPrice,
 @Min(0) @Max(99) Integer discountPercent,
 OffsetDateTime discountStartsAt, OffsetDateTime discountEndsAt) {}
