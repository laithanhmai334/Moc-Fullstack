package vn.moc.auth;

import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuthRepository {
  private final JdbcTemplate db;

  public AuthRepository(JdbcTemplate db) {
    this.db = db;
  }

  private static final String USER_COLUMNS = """
      u.*, (u.role NOT IN ('SHIPPER','EMPLOYEE') OR EXISTS (
        SELECT 1 FROM eligible_staff e WHERE e.id=u.id)) AS eligible
      """;

  public record Account(CurrentUser user, String hash, boolean enabled) {}

  public Optional<Account> byEmail(String email) {
    return db
        .query(
            "SELECT " + USER_COLUMNS + " FROM app_user u WHERE email=?",
            (rs, n) ->
                new Account(
                    new CurrentUser(
                        rs.getLong("id"),
                        rs.getString("email"),
                        rs.getString("name"),
                        rs.getString("role"), rs.getBoolean("eligible")),
                    rs.getString("password_hash"), rs.getBoolean("enabled")),
            email)
        .stream()
        .findFirst();
  }

  public CurrentUser create(String email, String hash, String name) {
    db.update("INSERT INTO app_user(email,password_hash,name) VALUES(?,?,?)", email, hash, name);
    return byEmail(email).orElseThrow().user();
  }

  public void session(String hash, long user, boolean mfaVerified, OffsetDateTime expiresAt, String verifiedHash) {
    int created = db.update("""
        INSERT INTO auth_session(token_hash,user_id,expires_at,last_activity_at,mfa_verified)
        SELECT ?,id,?,CURRENT_TIMESTAMP,? FROM app_user
        WHERE id=? AND enabled AND (CAST(? AS TEXT) IS NULL OR password_hash=?) FOR SHARE
        """, hash, expiresAt, mfaVerified, user, verifiedHash, verifiedHash);
    if (created == 0) throw new vn.moc.common.ApiException(
        org.springframework.http.HttpStatus.UNAUTHORIZED, "Không thể tạo phiên. Vui lòng đăng nhập lại.");
  }

  public record SessionUser(CurrentUser user, boolean mfaVerified) {}

  public Optional<SessionUser> resolve(String hash) {
    return db
        .query(
            "SELECT " + USER_COLUMNS + ",s.mfa_verified FROM app_user u JOIN auth_session s ON u.id=s.user_id WHERE s.token_hash=?"
                + " AND u.enabled AND s.expires_at > CURRENT_TIMESTAMP AND s.last_activity_at > CURRENT_TIMESTAMP - INTERVAL '60' MINUTE",
            (rs, n) ->
                new SessionUser(new CurrentUser(
                    rs.getLong("id"),
                    rs.getString("email"),
                    rs.getString("name"),
                    rs.getString("role"), rs.getBoolean("eligible")), rs.getBoolean("mfa_verified")),
            hash)
        .stream()
        .findFirst();
  }

  public record SessionStatus(String sessionRef, OffsetDateTime serverTime,
      OffsetDateTime lastActivityAt, OffsetDateTime idleExpiresAt, OffsetDateTime absoluteExpiresAt) {}

  public Optional<SessionStatus> sessionStatus(String hash) {
    return db.query(
        "SELECT session_ref,CURRENT_TIMESTAMP AS server_time,last_activity_at,"
        + "last_activity_at + INTERVAL '60' MINUTE AS idle_expires_at,expires_at FROM auth_session "
        + "WHERE token_hash=? AND expires_at>CURRENT_TIMESTAMP "
        + "AND last_activity_at>CURRENT_TIMESTAMP - INTERVAL '60' MINUTE",
        (r,n)->new SessionStatus(r.getString("session_ref"),r.getObject("server_time",OffsetDateTime.class),
          r.getObject("last_activity_at",OffsetDateTime.class),r.getObject("idle_expires_at",OffsetDateTime.class),
          r.getObject("expires_at",OffsetDateTime.class)),hash).stream().findFirst();
  }

  public boolean recordActivity(String hash) {
    int changed=db.update(
        "UPDATE auth_session SET last_activity_at=CURRENT_TIMESTAMP WHERE token_hash=? "
        + "AND expires_at>CURRENT_TIMESTAMP AND last_activity_at>CURRENT_TIMESTAMP - INTERVAL '60' MINUTE",hash);
    if(changed==0)revokeExpired(hash);
    return changed==1;
  }

  private void revokeExpired(String hash) {
    db.update("DELETE FROM auth_session WHERE token_hash=? AND "
        + "(expires_at<=CURRENT_TIMESTAMP OR last_activity_at<=CURRENT_TIMESTAMP - INTERVAL '60' MINUTE)",hash);
  }

  public int cleanupExpired() {
    return db.update("DELETE FROM auth_session WHERE expires_at<=CURRENT_TIMESTAMP "
        + "OR last_activity_at<=CURRENT_TIMESTAMP - INTERVAL '60' MINUTE");
  }

  public void revoke(String hash) {
    db.update("DELETE FROM auth_session WHERE token_hash=?", hash);
  }
}
