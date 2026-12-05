package vn.moc.catalogimport;

import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.catalogimport.ImportModels.*;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin/catalog-imports")
public class ImportController {
  private final ImportService service;
  private final DraftPublishService publisher;

  public ImportController(ImportService service, DraftPublishService publisher) {
    this.publisher = publisher;
    this.service = service;
  }

  @PostMapping(value = "/preview", consumes = "multipart/form-data")
  @ResponseStatus(HttpStatus.CREATED)
  public Preview preview(
      @AuthenticationPrincipal CurrentUser user, @RequestParam("file") MultipartFile file)
      throws IOException {
    if (file.isEmpty() || file.getSize() > JsonlPreviewParser.MAX_BYTES)
      throw ApiException.bad("File phải có dữ liệu và tối đa 10 MiB");
    return service.preview(admin(user), file.getBytes());
  }

  @GetMapping("/batches/{batchId}")
  public Preview preview(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID batchId) {
    return service.getPreview(admin(user), batchId.toString());
  }

  @PostMapping("/batches/{batchId}/confirm")
  public Receipt confirm(
      @AuthenticationPrincipal CurrentUser user,
      @PathVariable UUID batchId,
      @RequestBody ConfirmRequest input) {
    return service.confirm(admin(user), batchId.toString(), input.skipInvalidRows());
  }

  @GetMapping("/items")
  public DraftPage drafts(
      @AuthenticationPrincipal CurrentUser user,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size) {
    admin(user);
    return service.drafts(page, size);
  }

  @GetMapping("/items/{id}")
  public Draft draft(@AuthenticationPrincipal CurrentUser user, @PathVariable long id) {
    admin(user);
    return service.draft(id);
  }

  @PutMapping("/items/{id}")
  public Draft edit(@AuthenticationPrincipal CurrentUser user, @PathVariable long id,
      @RequestBody com.fasterxml.jackson.databind.JsonNode patch) {
    admin(user);
    return publisher.edit(id, patch);
  }

  public record PublishRequest(boolean active) {}

  @PostMapping("/items/{id}/publish")
  public DraftPublishService.Result publish(@AuthenticationPrincipal CurrentUser user,
      @PathVariable long id, @RequestBody PublishRequest request) {
    admin(user);
    return publisher.publish(id,request.active());
  }

  // Defense in depth: keeps the endpoints admin-only even if a broad URL rule is changed
  // accidentally.
  private long admin(CurrentUser user) {
    if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "Vui lòng đăng nhập");
    if (!"ADMIN".equals(user.role()))
      throw new ApiException(HttpStatus.FORBIDDEN, "Chỉ quản trị viên được nhập dữ liệu");
    return user.id();
  }
}
