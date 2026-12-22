package vn.moc.admin;

import java.time.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
public class StaffActivity {
  private final JdbcTemplate db;
  public StaffActivity(JdbcTemplate db) { this.db = db; }

  public static void log(JdbcTemplate db, long actor, String action, long target, String detail) {
    if (db.update("""
        INSERT INTO staff_activity(actor_id,actor_name,actor_role,action,target_id,detail)
        SELECT id,name,role,?,?,? FROM app_user WHERE id=?
        """, action,target,detail,actor) != 1) throw ApiException.missing();
  }

  record Entry(long id, OffsetDateTime at, long actor, String name, String role,
               String action, long target, String detail) {}
  record Sales(long actor, String name, long confirmed, long delivered, long revenue) {}
  record Report(List<Sales> sales, List<Entry> entries, boolean more) {}

  @GetMapping("/api/admin/employees/activity")
  @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
  Report report(@RequestParam String month, @RequestParam(defaultValue="0") int page,
                @RequestParam(defaultValue="0") long actor) {
    if (!month.matches("[12][0-9]{3}-(0[1-9]|1[0-2])") || page<0 || actor<0)
      throw ApiException.bad("Bộ lọc không hợp lệ");
    var start = YearMonth.parse(month).atDay(1).atStartOfDay(ZoneId.of("Asia/Ho_Chi_Minh"));
    var lo = start.toOffsetDateTime();
    var hi = start.plusMonths(1).toOffsetDateTime();
    var sales = db.query("""
        WITH people AS (
          SELECT id,name FROM app_user WHERE role='EMPLOYEE'
          UNION ALL
          SELECT DISTINCT ON (actor_id) actor_id,actor_name FROM staff_activity
          WHERE happened_at>=? AND happened_at<?
        ), stats AS (
          SELECT a.actor_id, count(*) confirmed,
            count(*) FILTER (WHERE a.status='DELIVERED') delivered, sum(a.revenue) revenue
          FROM employee_order_sales a
          WHERE a.happened_at>=? AND a.happened_at<?
          GROUP BY a.actor_id
        )
        SELECT people.id,coalesce(u.name,min(people.name)),s.confirmed,s.delivered,s.revenue
        FROM people LEFT JOIN app_user u ON u.id=people.id LEFT JOIN stats s ON s.actor_id=people.id
        GROUP BY people.id,u.name,s.confirmed,s.delivered,s.revenue
        ORDER BY s.revenue DESC NULLS LAST,s.confirmed DESC NULLS LAST,people.id
        """,(r,n)->new Sales(r.getLong(1),r.getString(2),r.getLong(3),r.getLong(4),r.getLong(5)),lo,hi,lo,hi);
    var entries = db.query("""
        SELECT id,happened_at,actor_id,actor_name,actor_role,action,target_id,detail FROM staff_activity
        WHERE happened_at>=? AND happened_at<? AND (?=0 OR actor_id=?)
        ORDER BY happened_at DESC,id DESC LIMIT 26 OFFSET ?
        """,(r,n)->new Entry(r.getLong(1),r.getObject(2,OffsetDateTime.class),r.getLong(3),
        r.getString(4),r.getString(5),r.getString(6),r.getLong(7),r.getString(8)),lo,hi,actor,actor,page*25L);
    return new Report(sales,entries.subList(0,Math.min(25,entries.size())),entries.size()>25);
  }
}
