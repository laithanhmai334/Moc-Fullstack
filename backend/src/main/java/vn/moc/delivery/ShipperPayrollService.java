package vn.moc.delivery;

import static vn.moc.delivery.PayrollCalculation.*;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.moc.common.ApiException;
import vn.moc.delivery.ShipperPayrollView.Discussion;

@Service
public class ShipperPayrollService {
  private final JdbcTemplate db;
  private final PayrollReader reader;

  public ShipperPayrollService(JdbcTemplate db, PayrollReader reader) {
    this.db = db;
    this.reader = reader;
  }

  public List<ShipperPayrollView> list(String month, int page) {
    if (page < 0 || page > 100000) throw ApiException.bad("Trang không hợp lệ");
    return reader.read(period(month),0,26,page * 25);
  }

  public List<ShipperPayrollView> all(String month) {
    return reader.read(period(month),0,Integer.MAX_VALUE,0).stream().filter(r -> r.revision()>0).toList();
  }

  public ShipperPayrollView mine(long id, String month) {
    return one(id,period(month));
  }

  @Transactional
  public ShipperPayrollView save(long id, String month, long base, long rate, long revision) {
    return save(id,month,base,rate,revision,null,null);
  }

  @Transactional
  public ShipperPayrollView save(long id, String month, long base, long rate, long revision,
      Long qualityBudget, Terms requested) {
    var period = period(month);
    var current = locked(id,period);
    if (current.paidAt() != null) throw new ApiException(HttpStatus.CONFLICT,"Bảng lương đã thanh toán");
    long budget = qualityBudget == null ? current.qualityBudget() : qualityBudget;
    // Old clients specified a fixed base and no attendance policy.
    Terms terms = requested != null ? requested : current.revision() > 0 ? current.terms() : Terms.defaults(Mode.FIXED).withCommission(current.terms().commissionPercent());
    if (!current.role().equals("EMPLOYEE") && terms.commissionPercent().signum() != 0)
      throw ApiException.bad("Hoa hồng doanh số chỉ áp dụng cho nhân viên");
    if (current.role().equals("EMPLOYEE") && (rate != 0 || terms.pickupRate() != 0 || terms.replacementRate() != 0))
      throw ApiException.bad("Chỉ shipper được tính tiền giao và lấy hàng");
    if (terms.approvedMinutes() > current.breakdown().extraMinutes()
        || terms.approvedMinutes() > 0 && terms.overtimeRate() == 0)
      throw ApiException.bad("Kiểm tra đơn giá và số phút tăng ca đã chấm");
    if (current.qualityBudget() == budget && current.basePay() == base && current.perDeliveryPay() == rate
        && current.terms().equals(terms) && current.revision() > 0) return current;
    if (current.revision() != revision) throw changed();
    db.update("""
        INSERT INTO shipper_payroll(shipper_id,period_start,base_pay,per_delivery_pay,quality_budget,staff_role,terms,revision)
        VALUES(?,?,?,?,?,?,?::jsonb,1)
        ON CONFLICT (shipper_id,period_start) DO UPDATE SET
          quality_budget=EXCLUDED.quality_budget,base_pay=EXCLUDED.base_pay,per_delivery_pay=EXCLUDED.per_delivery_pay,
          terms=EXCLUDED.terms,revision=shipper_payroll.revision+1
        """, id,period.atDay(1),base,rate,budget,current.role(),reader.encode(terms));
    return one(id,period);
  }

  @Transactional
  public ShipperPayrollView markPaid(long id, String month, long count, long revision, long admin) {
    return markPaid(id,month,count,revision,admin,null,null,null,null);
  }

  @Transactional
  public ShipperPayrollView markPaid(long id, String month, long count, long revision, long admin,
      Integer reduction, Long faults, String fingerprint, byte[] proof) {
    var period = period(month);
    var row = locked(id,period);
    if (!period.isBefore(YearMonth.now(VIETNAM))) throw ApiException.bad("Chỉ thanh toán kỳ lương đã kết thúc");
    if (row.revision() == 0) throw ApiException.bad("Cần lưu bảng lương trước khi ghi nhận thanh toán");
    if (row.qualityBudget() > 0 && (reduction == null || faults == null)
        || reduction != null && reduction != row.reductionPercent()
        || faults != null && faults != row.faultCount() || row.deliveryCount() != count) throw changed();
    boolean legacy = row.terms().equals(Terms.defaults(Mode.FIXED)) && row.role().equals("SHIPPER");
    if ((!legacy || fingerprint != null) && !row.fingerprint().equals(fingerprint)) throw changed();
    if (row.paidAt() != null && row.revision() - 1 == revision) return row;
    if (row.revision() != revision || row.paidAt() != null) throw changed();
    if (row.disputed()) throw ApiException.bad("Cần trả lời khiếu nại trước khi trả lương");
    if (row.breakdown().pending() > 0)
      throw ApiException.bad("Còn ca chưa chấm ra hoặc đơn nghỉ chưa duyệt");
    if (!legacy && proof == null) throw ApiException.bad("Vui lòng đính kèm ảnh chuyển khoản");
    db.update("""
        UPDATE shipper_payroll SET paid_penalty_percent=?,paid_fault_count=?,paid_delivery_count=?,
          paid_at=statement_timestamp(),paid_by=?,settlement=?::jsonb,proof=?,revision=revision+1
        WHERE shipper_id=? AND period_start=?
        """,row.reductionPercent(),row.faultCount(),count,admin,reader.encode(row.breakdown()),proof,id,period.atDay(1));
    return one(id,period);
  }

  @Transactional
  public ShipperPayrollView discuss(long id, String month, long revision, String message, Long admin) {
    var period = period(month);
    var row = locked(id,period);
    if (row.revision() == 0 || row.revision() != revision || row.disputed() != (admin != null)) throw changed();
    var history = new ArrayList<>(row.discussions());
    String now = Instant.now().toString();
    if (admin == null) {
      history.add(new Discussion(message.strip(),now,null,null,null));
    } else {
      var last = history.remove(history.size()-1);
      history.add(new Discussion(last.reason(),last.openedAt(),message.strip(),now,admin));
    }
    db.update("""
        UPDATE shipper_payroll SET discussions=?::jsonb,revision=revision+1 WHERE shipper_id=? AND period_start=?
        """,reader.encode(history),id,period.atDay(1));
    return one(id,period);
  }

  @Transactional
  public ShipperPayrollView receive(long id, String month, long revision) {
    var period = period(month);
    var row = locked(id,period);
    if (row.receivedAt() != null) return row;
    if (row.paidAt() == null || row.disputed() || row.revision() != revision) throw changed();
    db.update("""
        UPDATE shipper_payroll SET received_at=statement_timestamp(),revision=revision+1
        WHERE shipper_id=? AND period_start=?
        """,id,period.atDay(1));
    return one(id,period);
  }

  byte[] proof(long id, String month) {
    return db.query("""
        SELECT proof FROM shipper_payroll WHERE shipper_id=? AND period_start=? AND proof IS NOT NULL
        """,(rs,n) -> rs.getBytes(1),id,period(month).atDay(1)).stream().findFirst().orElseThrow(ApiException::missing);
  }

  private ShipperPayrollView locked(long id, YearMonth period) {
    if (db.queryForList("SELECT id FROM app_user WHERE id=? FOR NO KEY UPDATE",Long.class,id).isEmpty())
      throw ApiException.missing();
    return one(id,period);
  }

  private ShipperPayrollView one(long id, YearMonth period) {
    if (id <= 0) throw ApiException.missing();
    return reader.read(period,id,1,0).stream().findFirst().orElseThrow(ApiException::missing);
  }

  private YearMonth period(String value) {
    try {
      YearMonth month = YearMonth.parse(value);
      if (month.getYear() >= 2000 && !month.isAfter(YearMonth.now(VIETNAM))) return month;
    } catch (DateTimeParseException ignored) {
      // Same validation error for syntax and range.
    }
    throw ApiException.bad("Chọn tháng lương từ 01/2000 đến tháng hiện tại");
  }

  private ApiException changed() {
    return new ApiException(HttpStatus.CONFLICT, "Bảng lương đã thay đổi. Vui lòng tải lại và kiểm tra số liệu.");
  }
}
