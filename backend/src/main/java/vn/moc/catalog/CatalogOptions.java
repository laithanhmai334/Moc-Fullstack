package vn.moc.catalog;

import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;

@Service
public class CatalogOptions {
  private final JdbcTemplate db;

  public CatalogOptions(JdbcTemplate db) {
    this.db = db;
  }

  public record Option(long id, String name, boolean active) {}
  enum Kind {
    CATEGORY("category", 100), SKIN("skin_type", 40);
    final String table;
    final int max;
    Kind(String table, int max) {
      this.table = table;
      this.max = max;
    }
    static Kind parse(String value) {
      return switch (value) {
        case "categories" -> CATEGORY;
        case "skin-types" -> SKIN;
        default -> throw ApiException.missing();
      };
    }
  }

  public List<Option> list(Kind kind, boolean all) {
    return db.query("SELECT id,name,active FROM " + kind.table + (all ? "" : " WHERE active") + " ORDER BY id",
        (rs, n) -> new Option(rs.getLong(1), rs.getString(2), rs.getBoolean(3)));
  }

  public boolean hasSkin(String name) {
    return Boolean.TRUE.equals(db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM skin_type WHERE LOWER(name)=LOWER(?))", Boolean.class, name));
  }

  public List<String> activeSkinNames() {
    return db.queryForList("SELECT name FROM skin_type WHERE active ORDER BY id", String.class);
  }

  public List<String> lockActiveSkins() {
    return db.queryForList("SELECT name FROM skin_type WHERE active ORDER BY id FOR SHARE", String.class);
  }

  public void validateProduct(String skins, List<String> activeSkins, Product previous, long categoryId) {
    var stored = previous == null ? List.<String>of() : Arrays.stream(previous.skins().split(",")).map(String::strip).toList();
    var selected = Arrays.stream(skins.split(",", -1)).map(String::strip).toList();
    if (selected.stream().anyMatch(skin -> skin.isBlank() || (!activeSkins.contains(skin) && !stored.contains(skin))))
      throw ApiException.bad("Chọn loại da đang hoạt động");
    var active = db.queryForList("SELECT active FROM category WHERE id=? FOR SHARE", Boolean.class, categoryId);
    if (active.isEmpty() || (!active.get(0) && (previous == null || previous.categoryId() != categoryId)))
      throw ApiException.bad("Chọn danh mục đang hoạt động");
  }

  public Option create(Kind kind, String name) {
    String label = label(kind, name);
    long id = db.queryForObject("INSERT INTO " + kind.table + "(name) VALUES(?) RETURNING id", Long.class, label);
    return new Option(id, label, true);
  }

  @Transactional
  public Option update(Kind kind, long id, String name, boolean active) {
    String label = label(kind, name);
    String old = db.queryForList("SELECT name FROM " + kind.table + " WHERE id=? FOR UPDATE", String.class, id)
        .stream().findFirst().orElseThrow(ApiException::missing);
    db.update("UPDATE " + kind.table + " SET name=?,active=? WHERE id=?", label, active, id);
    if (kind == Kind.SKIN && !old.equals(label)) {
      db.update("""
          UPDATE product SET skins=(
            SELECT string_agg(CASE WHEN LOWER(BTRIM(token))=LOWER(?) THEN ? ELSE BTRIM(token) END, ',' ORDER BY position)
            FROM unnest(string_to_array(product.skins, ',')) WITH ORDINALITY AS parts(token,position)
          )
          WHERE EXISTS (SELECT 1 FROM unnest(string_to_array(product.skins, ',')) AS old_type(token)
            WHERE LOWER(BTRIM(token))=LOWER(?))
          """, old, label, old);
      db.update("UPDATE skin_profile SET skin=? WHERE LOWER(skin)=LOWER(?)", label, old);
    }
    return new Option(id, label, active);
  }

  public void archive(Kind kind, long id) {
    if (db.update("UPDATE " + kind.table + " SET active=FALSE WHERE id=?", id) == 0)
      throw ApiException.missing();
  }

  private String label(Kind kind, String name) {
    String value = name.strip();
    if (value.isBlank() || value.length() > kind.max || value.chars().anyMatch(Character::isISOControl)
        || (kind == Kind.SKIN && value.indexOf(',') >= 0))
      throw ApiException.bad("Tên tùy chọn không hợp lệ");
    return value;
  }
}
