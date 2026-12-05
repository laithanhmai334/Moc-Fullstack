package vn.moc.profile;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.catalog.CatalogOptions;
import vn.moc.common.ApiException;

@Repository
public class ProfileRepository {
  private final JdbcTemplate db;

  private final CatalogOptions options;

  public ProfileRepository(JdbcTemplate db, CatalogOptions options) {
    this.db = db;
    this.options = options;
  }

  public SkinProfile get(long id) {
    return db
        .query(
            "SELECT * FROM skin_profile WHERE user_id=?",
            (r, n) ->
              new SkinProfile(
                r.getString("skin"),
                r.getLong("budget"),
                r.getString("avoid"),
                r.getObject("category_id", Long.class)),
            id)
        .stream()
        .findFirst()
      .orElseGet(() -> new SkinProfile(options.activeSkinNames().stream().findFirst().orElse(""), 500000, "", null));
  }

  @Transactional
  public SkinProfile save(long id, SkinProfile p) {
    var active = options.lockActiveSkins();
    if (!active.contains(p.skin()) && !get(id).skin().equals(p.skin()))
      throw ApiException.bad("Chọn loại da đang hoạt động");
    db.update("""
        INSERT INTO skin_profile(user_id,skin,budget,avoid,category_id) VALUES(?,?,?,?,?)
        ON CONFLICT (user_id) DO UPDATE SET
          skin=EXCLUDED.skin,budget=EXCLUDED.budget,avoid=EXCLUDED.avoid,category_id=EXCLUDED.category_id
        """, id, p.skin(), p.budget(), p.avoid(), p.categoryId());
    return p;
  }
}
