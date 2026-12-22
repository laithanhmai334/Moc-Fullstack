package vn.moc.catalog;

import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
public class ProductController {
  private final ProductRepository repo;

  private final CatalogOptions options;

  public ProductController(ProductRepository repo, CatalogOptions options) {
    this.repo = repo;
    this.options = options;
  }

  public record Page<T>(List<T> items, int total, int page, int size) {}
  @GetMapping("/api/products")
  Page<?> list(
    @RequestParam(defaultValue = "") String q,
    @RequestParam(required = false) Long categoryId,
    @RequestParam(defaultValue = "") String skin,
    @RequestParam(defaultValue = "default") String sort,
    @RequestParam(defaultValue = "0") int page,
    @RequestParam(defaultValue = "12") int size,
    @RequestParam(defaultValue = "false") boolean cards) {

    if (page < 0
      || size < 1
      || size > 100
      || q.length() > 100
      || skin.length() > 40
      || (!skin.isEmpty() && !options.hasSkin(skin))
      || (categoryId != null && categoryId < 1)) {
      throw ApiException.bad("Bộ lọc không hợp lệ");
    }

    var results = cards ? repo.searchCards(q.trim(), categoryId, skin, sort, page, size)
        : repo.search(q.trim(), categoryId, skin, sort, page, size);
    return new Page<>(results.items(), results.total(), page, size);
  }

  @GetMapping("/api/products/availability")
  List<ProductRepository.Availability> availability(@RequestParam List<Long> ids) {
    if (ids.isEmpty() || ids.size() > 50 || ids.stream().anyMatch(id -> id == null || id < 1))
      throw ApiException.bad("Giỏ hàng phải có từ 1 đến 50 sản phẩm khác nhau");
    return repo.available(ids);
  }

  @GetMapping("/api/products/{id}")
  Product get(@PathVariable long id) {
    return repo.getPublic(id);
  }

  @GetMapping("/api/admin/products")
  List<Product> admin() {
    return repo.all(true);
  }

  @GetMapping("/api/admin/suppliers")
  List<Supplier> suppliers() {
    return repo.suppliers();
  }

  @GetMapping("/api/admin/products/sku-suggestion")
  Map<String, String> suggestSku(@RequestParam long categoryId) {
    return Map.of("sku", repo.suggestSku(categoryId));
  }

  @PostMapping("/api/admin/products")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Product create(@Valid @RequestBody ProductInput p) {
    options.validateProduct(p.skins(), options.lockActiveSkins(), null, p.categoryId());
    return repo.create(p);
  }

  @PutMapping("/api/admin/products/{id}")
  @Transactional
  public Product update(@PathVariable long id, @Valid @RequestBody ProductInput p,
      @org.springframework.security.core.annotation.AuthenticationPrincipal vn.moc.auth.CurrentUser user) {
    var activeSkins = options.lockActiveSkins();
    options.validateProduct(p.skins(), activeSkins, repo.get(id), p.categoryId());
    return repo.updateWithHistory(id, p, user.id());
  }

  @GetMapping("/api/health")
  Map<String, String> health() {
    return Map.of("status", "UP");
  }

  @PostMapping("/api/admin/products/activate-all")
  Map<String, Object> activateAll() {
    int updated = repo.activateAll();

    return Map.of(
      "updated", updated,
      "message", "Đã bật hiển thị " + updated + " sản phẩm"
    );
  }

  @GetMapping("/api/admin/products/{id}")
  public Product adminDetail(@PathVariable long id) {
    return repo.get(id);
  }
}
