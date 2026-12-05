package vn.moc.catalogimport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.moc.catalogimport.ImportModels.*;
import vn.moc.common.ApiException;

@Repository
public class ImportRepository {
  private final JdbcTemplate db;
  private final ObjectMapper mapper;

  public ImportRepository(JdbcTemplate db, ObjectMapper mapper) {
    this.db = db;
    this.mapper = mapper;
  }

  public record StoredBatch(
      long owner, String status, OffsetDateTime expiresAt, Preview preview, Receipt receipt) {}

  public void savePreview(long user, String sha, Preview preview) {
    db.update(
        "INSERT INTO catalog_import_batch(id,created_by,file_sha256,preview,expires_at)"
            + " VALUES(?,?,?,CAST(? AS JSONB),?)",
        preview.batchId(),
        user,
        sha,
        write(preview),
        preview.expiresAt());
  }

  public StoredBatch batch(String id, boolean lock) {
    return db
        .query(
            "SELECT * FROM catalog_import_batch WHERE id=?" + (lock ? " FOR UPDATE" : ""),
            (rs, n) ->
                new StoredBatch(
                    rs.getLong("created_by"),
                    rs.getString("status"),
                    rs.getObject("expires_at", OffsetDateTime.class),
                    read(rs.getString("preview"), Preview.class),
                    rs.getString("receipt") == null
                        ? null
                        : read(rs.getString("receipt"), Receipt.class)),
            id)
        .stream()
        .findFirst()
        .orElseThrow(ApiException::missing);
  }

  public int insertDraft(long user, String batch, JsonNode p) {
    // Unique(source,source_key) also protects concurrent uploads by different admins.
    // Existing drafts or imported items are skipped, never overwritten.
    return db.update(
        "INSERT INTO product_import_item(source,source_key,payload,first_batch_id,created_by)"
            + " VALUES(?,?,CAST(? AS JSONB),?,?) ON CONFLICT DO NOTHING",
        p.path("source").asText(),
        p.path("source_key").asText(),
        write(p),
        batch,
        user);
  }

  public void confirm(String id, Receipt receipt) {
    db.update(
        "UPDATE catalog_import_batch SET status='CONFIRMED',receipt=CAST(? AS JSONB) WHERE id=?",
        write(receipt),
        id);
  }

  public DraftPage drafts(int page, int size) {
    long total =
        Objects.requireNonNull(
            db.queryForObject("SELECT COUNT(*) FROM product_import_item WHERE status='DRAFT' AND product_id IS NULL", Long.class));
    var rows =
        db.query(
            "SELECT * FROM product_import_item WHERE status='DRAFT' AND product_id IS NULL ORDER BY id DESC LIMIT ? OFFSET ?",
            (rs, n) ->
                new Draft(
                    rs.getLong("id"),
                    rs.getString("source"),
                    rs.getString("source_key"),
                    rs.getString("status"),
                    rs.getObject("product_id", Long.class),
                    rs.getObject("created_at", OffsetDateTime.class),
                    readNode(rs.getString("payload"))),
            size,
            (long) page * size);
    return new DraftPage(rows, total, page, size);
  }

  public Draft draft(long id) {
    return db
        .query(
            "SELECT * FROM product_import_item WHERE id=?",
            (rs, n) ->
                new Draft(
                    rs.getLong("id"),
                    rs.getString("source"),
                    rs.getString("source_key"),
                    rs.getString("status"),
                    rs.getObject("product_id", Long.class),
                    rs.getObject("created_at", OffsetDateTime.class),
                    readNode(rs.getString("payload"))),
            id)
        .stream()
        .findFirst()
        .orElseThrow(ApiException::missing);
  }

  private String write(Object value) {
    try {
      return mapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Không mã hóa được dữ liệu nhập", e);
    }
  }

  private JsonNode readNode(String value) {
    try {
      JsonNode node = mapper.readTree(value);
      // H2 compatibility mode can return a JSON string for CAST(varchar AS JSONB).
      // PostgreSQL returns the JSON object directly. Accept either representation.
      return node.isTextual() ? mapper.readTree(node.asText()) : node;
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Dữ liệu nhập lưu trữ không hợp lệ", e);
    }
  }

  private <T> T read(String value, Class<T> type) {
    try {
      return mapper.treeToValue(readNode(value), type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Không đọc được dữ liệu nhập", e);
    }
  }
}
