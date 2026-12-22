package vn.moc.catalogimport;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.List;

public final class ImportModels {
  static final String CSV_SOURCE = "admin:csv";

  private ImportModels() {}

  public record PreviewRow(
      int line,
      String name,
      boolean valid,
      List<String> errors,
      List<String> warnings,
      JsonNode payload) {}

  public record Preview(
      String batchId,
      int totalRows,
      int validRows,
      int invalidRows,
      OffsetDateTime expiresAt,
      List<PreviewRow> rows) {}

  public record ConfirmRequest(boolean skipInvalidRows) {}

  public record Receipt(
      String batchId, int createdDrafts, int skippedExisting, int skippedInvalid) {}

  public record Draft(
      long id,
      String source,
      String sourceKey,
      String status,
      Long productId,
      OffsetDateTime createdAt,
      JsonNode payload) {}

  public record DraftPage(List<Draft> items, long total, int page, int size) {}
}
