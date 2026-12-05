package vn.moc.catalogimport;

import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.catalogimport.ImportModels.*;
import vn.moc.common.ApiException;

@Service
public class ImportService {
  private final JsonlPreviewParser parser;
  private final ImportRepository repo;

  public ImportService(JsonlPreviewParser parser, ImportRepository repo) {
    this.parser = parser;
    this.repo = repo;
  }

  public Preview preview(long user, byte[] bytes) {
    return previewRows(user,bytes,parser.parse(bytes));
  }

  public Preview previewRows(long user,byte[] bytes,List<PreviewRow> rows) {
    int valid = (int) rows.stream().filter(PreviewRow::valid).count();
    var preview =
        new Preview(
            UUID.randomUUID().toString(),
            rows.size(),
            valid,
            rows.size() - valid,
            OffsetDateTime.now(ZoneOffset.UTC).plusHours(24),
            rows);
    // Reject the entire file: invalid previews are never persisted.
    if (preview.invalidRows() == 0) repo.savePreview(user, sha(bytes), preview);
    return preview;
  }

  public Preview getPreview(long user, String batch) {
    var stored = repo.batch(batch, false);
    checkOwner(user, stored);
    return stored.preview();
  }

  @Transactional
  public Receipt confirm(long user, String batch, boolean skipInvalidRows) {
    var stored = repo.batch(batch, true);
    checkOwner(user, stored);
    if (stored.status().equals("CONFIRMED")) return stored.receipt();
    if (!stored.expiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC)))
      throw ApiException.bad("Bản xem trước đã hết hạn 24 giờ. Tải file lại.");
    var preview = stored.preview();
    if (preview.invalidRows() > 0)
      throw ApiException.bad("File có dòng lỗi. Phải sửa toàn bộ lỗi trước khi nhập.");
    if (preview.validRows() == 0) throw ApiException.bad("Không có dòng hợp lệ để lưu bản nháp");
    int created = 0, existing = 0;
    // Deterministic key order avoids unique-key deadlocks between overlapping batches.
    var validRows =
        preview.rows().stream()
            .filter(PreviewRow::valid)
            .sorted(Comparator.comparing(r -> r.payload().path("source_key").asText()))
            .toList();
    for (var row : validRows) {
      if (repo.insertDraft(user, batch, row.payload()) == 1) created++;
      else existing++;
    }
    var receipt = new Receipt(batch, created, existing, preview.invalidRows());
    repo.confirm(batch, receipt);
    return receipt;
  }

  public DraftPage drafts(int page, int size) {
    if (page < 0 || size < 1 || size > 100) throw ApiException.bad("page >= 0; size từ 1 đến 100");
    return repo.drafts(page, size);
  }

  public Draft draft(long id) {
    return repo.draft(id);
  }

  private void checkOwner(long user, ImportRepository.StoredBatch batch) {
    if (user != batch.owner()) throw ApiException.missing();
  }

  private String sha(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
