package vn.moc.config;

import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AdminSeeder implements CommandLineRunner {
  private final JdbcTemplate db;
  private final PasswordEncoder encoder;
  private final String email, password;

  public AdminSeeder(
      JdbcTemplate db,
      PasswordEncoder encoder,
      @Value("${moc.seed-admin-email}") String email,
      @Value("${moc.seed-admin-password}") String password) {
    this.db = db;
    this.encoder = encoder;
    this.email = email;
    this.password = password;
  }

  public void run(String... args) {
    if (email.isBlank() || password.isBlank()) return;
    if (password.length() < 12 || password.length() > 72)
      throw new IllegalStateException("ADMIN_PASSWORD phải có 12–72 ký tự");
    String normalized = email.trim().toLowerCase(Locale.ROOT);
    if (db.queryForObject("SELECT count(*) FROM app_user WHERE email=?", Integer.class, normalized)
        == 0)
      db.update(
          "INSERT INTO app_user(email,password_hash,name,role) VALUES(?,?,?,'ADMIN')",
          normalized,
          encoder.encode(password),
          "Quản trị Mộc");
  }
}
