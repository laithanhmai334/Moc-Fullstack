package vn.moc.catalog;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CategoryRepository {

  private final JdbcTemplate db;

  public CategoryRepository(JdbcTemplate db) {
    this.db = db;
  }

  public List<Category> findActive() {
    String sql = """
        SELECT id, name
        FROM category
        WHERE active = TRUE
        ORDER BY id
        """;

    return db.query(
      sql,
      (resultSet, rowNumber) -> new Category(
        resultSet.getLong("id"),
        resultSet.getString("name")
      )
    );
  }
}
