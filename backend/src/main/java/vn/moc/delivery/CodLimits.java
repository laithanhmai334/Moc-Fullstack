package vn.moc.delivery;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;

@Service
public class CodLimits {
  public record Policy(@Positive @Max(8760) int limitHours,
      @Positive @Max(9007199254740991L) long limitAmount,
      @Positive @Max(8760) int remindHours, @Positive @Max(8760) int warnHours,
      @Positive @Max(9007199254740991L) long warnAmount,
      @Positive @Max(8760) int escalateHours, @Positive @Max(8760) int reviewHours,
      @Positive @Max(8760) int discrepancyHours) {}

  public record Status(long shipperId, String name, boolean custom, Policy policy,
      long balance, long awaiting, long oldestMinutes, Long orderId,
      boolean timeBlocked, boolean amountBlocked) {}
  public record Overview(Policy defaults, List<Status> shippers) {}

  private final JdbcTemplate db;
  private static final String SELECT = """
      SELECT *,floor(extract(epoch FROM oldest)/60)::bigint AS minutes FROM cod_shipper_status
      """;

  public CodLimits(JdbcTemplate db) { this.db = db; }

  private Policy policy(ResultSet rs) throws SQLException {
    return new Policy(rs.getInt("limit_hours"), rs.getLong("limit_amount"),
        rs.getInt("remind_hours"), rs.getInt("warn_hours"), rs.getLong("warn_amount"),
        rs.getInt("escalate_hours"), rs.getInt("review_hours"), rs.getInt("discrepancy_hours"));
  }

  private Status status(ResultSet rs, int row) throws SQLException {
    return new Status(rs.getLong("shipper_id"), rs.getString("name"), rs.getBoolean("custom"),
        policy(rs), rs.getLong("balance"), rs.getLong("awaiting"), rs.getLong("minutes"),
        rs.getObject("order_id", Long.class), rs.getBoolean("time_blocked"), rs.getBoolean("amount_blocked"));
  }

  public Status read(long shipperId) {
    return db.query(SELECT + " WHERE shipper_id=?", this::status, shipperId).stream()
        .findFirst().orElseThrow(ApiException::missing);
  }

  public Overview overview() {
    var defaults = db.queryForObject("SELECT * FROM cod_policy WHERE shipper_id IS NULL",
        (rs, row) -> policy(rs));
    return new Overview(defaults, db.query(SELECT +
        " WHERE balance>0 OR custom ORDER BY (time_blocked OR amount_blocked) DESC,oldest DESC,shipper_id",
        this::status));
  }

  private void lockShipper(long id) {
    if (db.queryForList("SELECT id FROM app_user WHERE id=? AND role='SHIPPER' FOR NO KEY UPDATE", id).isEmpty())
      throw ApiException.missing();
  }

  public void requireAvailable(long id) {
    // Complete, handover, verification and new pickups share this lock.
    lockShipper(id);
    var state = read(id);
    if (state.amountBlocked() || state.timeBlocked()) {
      String reason = state.amountBlocked() ? "đã đạt hạn mức tiền COD" : "đã quá hạn bàn giao COD";
      throw new ApiException(HttpStatus.CONFLICT, "Shipper " + reason
          + ". Vui lòng hoàn tất đối soát trước khi nhận đơn COD mới.");
    }
  }

  @Transactional
  public Overview save(Long shipperId, Policy p, long adminId) {
    if (p.remindHours() > p.warnHours())
      throw ApiException.bad("Mốc nhắc shipper phải sớm hơn hoặc bằng mốc cảnh báo chung");
    if (shipperId != null) {
      lockShipper(shipperId);
      db.update("DELETE FROM cod_policy WHERE shipper_id=?", shipperId);
      db.update("""
          INSERT INTO cod_policy(limit_hours,limit_amount,remind_hours,warn_hours,warn_amount,
            escalate_hours,review_hours,discrepancy_hours,changed_by,shipper_id)
          VALUES(?,?,?,?,?,?,?,?,?,?)
          """, p.limitHours(), p.limitAmount(), p.remindHours(), p.warnHours(), p.warnAmount(),
          p.escalateHours(), p.reviewHours(), p.discrepancyHours(), adminId, shipperId);
    } else {
      db.update("""
          UPDATE cod_policy SET limit_hours=?,limit_amount=?,remind_hours=?,warn_hours=?,warn_amount=?,
            escalate_hours=?,review_hours=?,discrepancy_hours=?,changed_by=?,changed_at=statement_timestamp()
          WHERE shipper_id IS NULL
          """, p.limitHours(), p.limitAmount(), p.remindHours(), p.warnHours(), p.warnAmount(),
          p.escalateHours(), p.reviewHours(), p.discrepancyHours(), adminId);
    }
    return overview();
  }

  @Transactional
  public Overview reset(long shipperId) {
    lockShipper(shipperId);
    db.update("DELETE FROM cod_policy WHERE shipper_id=?", shipperId);
    return overview();
  }

  // The caller holds the order lock, including when a handover races the scheduler.
  public static void reviewOverdue(JdbcTemplate db, long orderId) {
    int changed = db.update("""
        INSERT INTO order_dispute(order_id,kind,note,subject_id,fault_role,incident)
        SELECT order_id,'DELIVERY_FAULT','Chậm nộp COD quá 24 giờ',shipper_id,'SHIPPER','cod24-' || order_id
        FROM cod_outstanding c WHERE order_id=? AND balance>0 AND status<>'SUBMITTED'
          AND held>=interval '24 hours'
          AND NOT EXISTS (SELECT 1 FROM order_dispute q WHERE q.order_id=c.order_id
            AND q.incident IN ('cod24-' || c.order_id,'cod48-' || c.order_id))
        """, orderId);
    changed += db.update("""
        UPDATE order_dispute q SET incident='cod48-' || q.order_id,
          note='Nghiêm trọng · Chậm nộp COD quá 48 giờ'
        FROM cod_outstanding c WHERE q.order_id=? AND c.order_id=q.order_id
          AND q.incident='cod24-' || q.order_id AND q.state='OPEN'
          AND c.balance>0 AND c.status<>'SUBMITTED' AND c.held>=interval '48 hours'
        """, orderId);
    if (changed > 0)
      db.update("INSERT INTO order_notification(order_id,audience,kind) VALUES(?,'ADMIN','FAULT_REPORT')", orderId);
  }

  @Scheduled(initialDelay=10000, fixedDelay=60000)
  @Transactional
  public void alert() {
    var overdue = db.queryForList("""
        SELECT o.id FROM shop_order o JOIN cod_outstanding c ON c.order_id=o.id
        WHERE c.balance>0 AND c.status<>'SUBMITTED' AND c.held>=interval '24 hours'
          AND NOT EXISTS (SELECT 1 FROM order_dispute q WHERE q.order_id=o.id AND
            (q.incident='cod48-' || o.id OR (q.incident='cod24-' || o.id
             AND (q.state<>'OPEN' OR c.held<interval '48 hours'))))
        ORDER BY o.id LIMIT 200 FOR UPDATE OF o SKIP LOCKED
        """, Long.class);
    for (long id : overdue) reviewOverdue(db, id);
    db.update("""
        WITH outstanding AS (
          SELECT c.*,s.limit_hours,s.limit_amount,s.remind_hours,s.warn_hours,s.warn_amount,
            s.escalate_hours,s.review_hours,s.discrepancy_hours,s.balance AS total,
            row_number() OVER (PARTITION BY c.shipper_id ORDER BY c.balance>0 DESC,c.held DESC,c.order_id) AS seq
          FROM cod_outstanding c JOIN cod_shipper_status s USING(shipper_id)
        ), alerts AS (
          SELECT c.*,a.kind,a.to_shipper,a.to_admin FROM outstanding c
          CROSS JOIN LATERAL (VALUES
            (CASE WHEN status='SUBMITTED' OR balance=0 THEN NULL
                  WHEN held>=make_interval(hours=>greatest(escalate_hours,limit_hours)) THEN 'COD_LIMIT_ESCALATED'
                  WHEN held>=make_interval(hours=>limit_hours) THEN 'COD_LIMIT_LATE'
                  WHEN held>=make_interval(hours=>warn_hours) THEN 'COD_LIMIT_WARNING'
                  WHEN held>=make_interval(hours=>remind_hours) THEN 'COD_LIMIT_REMINDER' END,
              true,held>=make_interval(hours=>least(warn_hours,limit_hours))),
            (CASE WHEN seq=1 AND total>=limit_amount THEN 'COD_LIMIT_AMOUNT'
                  WHEN seq=1 AND total>=warn_amount THEN 'COD_LIMIT_NEAR_AMOUNT' END,true,true),
            (CASE WHEN status='SUBMITTED' AND cod_work_clock(statement_timestamp())-cod_work_clock(recorded_at)
                    >=make_interval(hours=>review_hours) THEN 'COD_LIMIT_REVIEW' END,false,true),
            (CASE WHEN status='DISCREPANCY' AND statement_timestamp()-recorded_at
                    >=make_interval(hours=>discrepancy_hours) THEN 'COD_LIMIT_DIFFERENCE' END,true,true)
          ) a(kind,to_shipper,to_admin) WHERE a.kind IS NOT NULL
        )
        INSERT INTO order_notification(order_id,audience,shipper_id,kind,cod_revision)
        SELECT order_id,'SHIPPER',shipper_id,kind,revision FROM alerts WHERE to_shipper
        UNION ALL
        SELECT order_id,'ADMIN',NULL,kind,revision FROM alerts WHERE to_admin
        ON CONFLICT DO NOTHING
        """);
  }
}
