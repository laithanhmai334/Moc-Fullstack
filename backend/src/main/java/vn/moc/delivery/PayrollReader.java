package vn.moc.delivery;

import static vn.moc.delivery.PayrollCalculation.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.moc.delivery.ShipperPayrollView.Discussion;

@Repository
class PayrollReader {
  private final NamedParameterJdbcTemplate db;
  private final ObjectMapper mapper;

  PayrollReader(NamedParameterJdbcTemplate db, ObjectMapper mapper) {
    this.db = db;
    this.mapper = mapper;
  }

  private static final String QUERY = """
      WITH staff AS (
        SELECT u.id,u.name,coalesce(p.staff_role,x.role,u.role) AS role,p.revision,p.paid_at,p.received_at,
          p.proof IS NOT NULL AS has_proof,p.discussions,p.paid_delivery_count,p.settlement,
          p.paid_fault_count,p.paid_penalty_percent,
          prior.shipper_id IS NOT NULL AS inherited,
          coalesce(p.base_pay,prior.base_pay,0) AS base_pay,
          coalesce(p.per_delivery_pay,prior.per_delivery_pay,0) AS rate,
          coalesce(p.quality_budget,prior.quality_budget,0) AS budget,
          CASE WHEN p.revision IS NULL THEN prior.terms ELSE p.terms END AS terms
        FROM app_user u LEFT JOIN shipper_payroll p ON p.shipper_id=u.id AND p.period_start=:start
        LEFT JOIN LATERAL (
          SELECT role FROM staff_exit WHERE user_id=u.id AND ended_at>=:lo AND ended_at<:hi
            AND u.role='CUSTOMER' ORDER BY ended_at DESC LIMIT 1
        ) x ON true
        LEFT JOIN shipper_payroll prior ON p.revision IS NULL AND prior.shipper_id=u.id
          AND prior.period_start=:prior AND prior.staff_role=coalesce(x.role,u.role)
        WHERE (u.role IN ('SHIPPER','EMPLOYEE') OR p.revision IS NOT NULL OR x.role IS NOT NULL)
          AND (:id=0 OR u.id=:id)
        ORDER BY u.id LIMIT :limit OFFSET :offset
      )
      SELECT s.*,coalesce(paid_fault_count,f.cnt) AS faults,
        coalesce(paid_penalty_percent,f.reduction) AS reduction,
        a.shifts,t.tasks,sales.revenue,
        CASE WHEN s.revision IS NULL AND s.role='EMPLOYEE' THEN (
          SELECT CAST(prev.terms->>'commissionPercent' AS numeric) FROM shipper_payroll prev
          WHERE prev.shipper_id=s.id AND prev.period_start<:start AND prev.staff_role='EMPLOYEE'
          ORDER BY prev.period_start DESC LIMIT 1
        ) END AS prior_percent
      FROM staff s
      LEFT JOIN LATERAL (
        SELECT sum(revenue) revenue FROM employee_order_sales
        WHERE actor_id=s.id AND happened_at>=:lo AND happened_at<:hi
      ) sales ON s.paid_at IS NULL AND s.role='EMPLOYEE'
      LEFT JOIN LATERAL (
        SELECT count(*) AS cnt,least(100,coalesce(sum(CASE severity WHEN 'MINOR' THEN 10
          WHEN 'MAJOR' THEN 30 ELSE 100 END),0)) AS reduction
        FROM order_fault WHERE user_id=s.id AND role=s.role AND revoked_at IS NULL
          AND created_at>=:lo AND created_at<:hi
      ) f ON s.paid_at IS NULL
      LEFT JOIN LATERAL (
        SELECT json_agg(json_build_object('day',work_date,'starts',starts,'ends',work_date + ends,
          'arrival',clock_in,'departure',clock_out,'leave',leave_status) ORDER BY work_date,starts) shifts
        FROM staff_shift WHERE user_id=s.id AND work_date>=:start AND work_date<:endDate
      ) a ON s.paid_at IS NULL
      LEFT JOIN LATERAL (
        SELECT json_agg(json_build_object('kind',kind,'orderId',order_id,'exchangeId',exchange_id,
          'completedAt',done) ORDER BY done,order_id,kind,exchange_id) tasks FROM (
          SELECT 'DELIVERY' kind,order_id,NULL::bigint exchange_id,completed_at done FROM order_delivery
            WHERE shipper_id=s.id AND status='DELIVERED' AND completed_at>=:lo AND completed_at<:hi
          UNION ALL SELECT 'PICKUP',order_id,id,return_picked_up_at FROM order_exchange
            WHERE return_shipper_id=s.id AND return_picked_up_at>=:lo AND return_picked_up_at<:hi
          UNION ALL SELECT 'REPLACEMENT',order_id,id,completed_at FROM order_exchange
            WHERE replacement_shipper_id=s.id AND status='COMPLETED' AND completed_at>=:lo AND completed_at<:hi
        ) events
      ) t ON s.paid_at IS NULL AND s.role='SHIPPER'
      ORDER BY s.id
      """;

  List<ShipperPayrollView> read(YearMonth month, long id, int limit, int offset) {
    var start = month.atDay(1);
    var now = LocalDateTime.now(VIETNAM);
    return db.query(QUERY, Map.of("id",id,"limit",limit,"offset",offset,
        "prior",start.minusMonths(1),"start",start,"endDate",start.plusMonths(1),
        "lo",start.atStartOfDay(VIETNAM).toOffsetDateTime(),
        "hi",start.plusMonths(1).atStartOfDay(VIETNAM).toOffsetDateTime()),
        (rs,n) -> map(rs,month,now));
  }

  private record Attendance(LocalDate day, LocalTime starts, LocalDateTime ends, OffsetDateTime arrival,
      OffsetDateTime departure, String leave) {}

  private ShipperPayrollView map(ResultSet rs, YearMonth month, LocalDateTime now) throws SQLException {
    long id = rs.getLong("id"), base = rs.getLong("base_pay"), rate = rs.getLong("rate");
    long revision = rs.getLong("revision"), budget = rs.getLong("budget"), faults = rs.getLong("faults");
    int reduction = rs.getInt("reduction");
    long quality = budget * (100 - reduction) / 100;
    var paid = rs.getObject("paid_at", OffsetDateTime.class);
    var role = rs.getString("role");
    boolean inherited = rs.getBoolean("inherited");
    var terms = rs.getString("terms") == null
        ? Terms.defaults(revision == 0 && !inherited ? Mode.MONTHLY : Mode.FIXED)
        : decode(rs.getString("terms"), Terms.class);
    if (inherited) terms = terms.recurring();
    if (rs.getBigDecimal("prior_percent") != null) terms = terms.withCommission(rs.getBigDecimal("prior_percent"));
    Breakdown detail;
    long count;
    if (paid != null) {
      count = rs.getLong("paid_delivery_count");
      detail = rs.getString("settlement") == null
          ? new Breakdown(0,0,0,0,0,0,base,base,0,count * rate,List.of(),List.of(),true,0,0)
          : decode(rs.getString("settlement"), Breakdown.class);
    } else {
      List<Shift> shifts = new ArrayList<>();
      if (rs.getString("shifts") != null) {
        for (var a : decode(rs.getString("shifts"), Attendance[].class))
          shifts.add(Shift.of(a.day,a.starts,a.ends,a.arrival,a.departure,a.leave,now));
      }
      List<Task> tasks = new ArrayList<>();
      if (rs.getString("tasks") != null) {
        for (var task : decode(rs.getString("tasks"), Task[].class)) {
          long amount = switch (task.kind()) {
            case "PICKUP" -> terms.pickupRate();
            case "REPLACEMENT" -> terms.replacementRate();
            default -> rate;
          };
          tasks.add(new Task(task.kind(),task.orderId(),task.exchangeId(),
              OffsetDateTime.parse(task.completedAt()).toInstant().toString(),amount));
        }
      }
      count = tasks.stream().filter(t -> t.kind().equals("DELIVERY")).count();
      detail = calculate(terms,base,shifts,tasks,rs.getLong("revenue"));
    }
    long total = detail.timePay() + detail.overtimePay() + detail.taskPay() + quality + terms.kpiBonus() + terms.allowance() + detail.commissionPay();
    String fingerprint = digest(encode(List.of(id,month.toString(),role,terms,base,rate,budget,faults,reduction,detail)));
    return new ShipperPayrollView(id,rs.getString("name"),month.toString(),count,base,rate,total,revision,paid,
        budget,quality,faults,reduction,role,inherited,terms,detail,fingerprint,rs.getBoolean("has_proof"),
        rs.getObject("received_at",OffsetDateTime.class),rs.getString("discussions") == null ? List.of()
            : List.of(decode(rs.getString("discussions"), Discussion[].class)));
  }

  String encode(Object value) {
    try { return mapper.writeValueAsString(value); }
    catch (JsonProcessingException e) { throw new IllegalStateException(e); }
  }

  private <T> T decode(String value, Class<T> type) {
    try { return mapper.readValue(value,type); }
    catch (JsonProcessingException e) { throw new IllegalStateException("Invalid payroll data",e); }
  }

  private static String digest(String data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
  }
}
