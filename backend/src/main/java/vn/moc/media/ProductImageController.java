package vn.moc.media;
import java.io.IOException;
import java.util.Map;
import org.springframework.core.io.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
@RestController
public class ProductImageController {
 private final ProductImageStorage storage;
 public ProductImageController(ProductImageStorage storage){this.storage=storage;}
 @PostMapping(value="/api/admin/product-images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 @ResponseStatus(HttpStatus.CREATED)
 public Map<String,String> upload(@AuthenticationPrincipal CurrentUser user,@RequestParam("file") MultipartFile file) throws IOException {
  if(user==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"Vui lòng đăng nhập");
  if(!"ADMIN".equals(user.role()))throw new ApiException(HttpStatus.FORBIDDEN,"Chỉ admin được tải ảnh");
  return Map.of("imageUrl",storage.save(file));
 }
 @GetMapping("/api/product-images/{name}")
 public ResponseEntity<Resource> image(@PathVariable String name){
  return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
   .header("X-Content-Type-Options","nosniff")
   .header("Cache-Control","public, max-age=31536000, immutable")
   .body(new FileSystemResource(storage.get(name)));
 }
}
