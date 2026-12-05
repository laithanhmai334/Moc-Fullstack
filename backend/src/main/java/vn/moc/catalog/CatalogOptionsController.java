package vn.moc.catalog;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import static vn.moc.catalog.CatalogOptions.Kind;

@RestController
public class CatalogOptionsController {
  private final CatalogOptions options;

  public CatalogOptionsController(CatalogOptions options) {
    this.options = options;
  }

  public record Name(@NotBlank @Size(max=100) String name) {}
  public record Edit(@NotBlank @Size(max=100) String name, @NotNull Boolean active) {}

  @GetMapping("/api/skin-types")
  List<CatalogOptions.Option> skinTypes() {
    return options.list(Kind.SKIN, false);
  }

  @GetMapping("/api/admin/catalog-options/{kind}")
  List<CatalogOptions.Option> all(@PathVariable String kind) {
    return options.list(Kind.parse(kind), true);
  }

  @PostMapping("/api/admin/catalog-options/{kind}")
  @ResponseStatus(HttpStatus.CREATED)
  CatalogOptions.Option create(@PathVariable String kind, @Valid @RequestBody Name input) {
    return options.create(Kind.parse(kind), input.name());
  }

  @PutMapping("/api/admin/catalog-options/{kind}/{id}")
  CatalogOptions.Option update(@PathVariable String kind, @PathVariable long id, @Valid @RequestBody Edit input) {
    return options.update(Kind.parse(kind), id, input.name(), input.active());
  }

  @DeleteMapping("/api/admin/catalog-options/{kind}/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void archive(@PathVariable String kind, @PathVariable long id) {
    options.archive(Kind.parse(kind), id);
  }
}
