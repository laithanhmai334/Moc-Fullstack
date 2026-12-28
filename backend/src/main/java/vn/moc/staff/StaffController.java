package vn.moc.staff;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;

@RestController
public class StaffController {
  private final JdbcTemplate db;
  private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

  public StaffController(JdbcTemplate db) { this.db = db; }

  record Details(@NotNull LocalDate birthDate, @NotNull @Pattern(regexp="[0-9]{12}", message="CCCD phải có đúng 12 chữ số") String citizenId,
      @NotNull @Pattern(regexp="(?:[0-9]{10}(?:-?[0-9]{3})?|[0-9]{12})", message="Mã số thuế phải có 10, 12 hoặc 13 chữ số") String taxCode,
      @NotBlank @Size(max=100) String bankName, @NotNull @Pattern(regexp="[0-9]{4,32}") String bankAccount,
      @NotBlank @Size(max=120) String accountHolder, @NotBlank @Size(max=100) String position,
      @Size(max=300) String accessNote) {}
  record Registration(@NotNull @Size(min=5,max=7,message="Chọn từ 5 đến 7 ngày làm việc") List<@NotNull LocalDate> dates,
      @NotNull LocalTime starts, @NotNull LocalTime ends, @Size(max=200) String note) {}
  record ExtraShifts(@NotNull @Size(min=1,max=7,message="Chọn từ 1 đến 7 ngày bổ sung") List<@NotNull LocalDate> dates,
      @NotNull LocalTime starts, @NotNull LocalTime ends,
      @NotBlank(message="Hãy ghi lý do thêm ca") @Size(max=200) String reason) {}
  record Submission(@PositiveOrZero long revision, @NotNull @Valid Details details, @Valid Registration shift) {}
  record Decision(@Positive long revision, @NotNull Boolean approve, @Size(max=500) String feedback) {}
  record Leave(@NotBlank @Size(max=300) String reason) {}
  record LeaveDecision(@NotNull Boolean approve) {}
  record Summary(long id, String name, String email, String role, String status, int leaveRequests) {}
  record Shift(long id, LocalDate date, LocalTime starts, LocalTime ends, String note, OffsetDateTime clockIn,
      OffsetDateTime clockOut, int lateMinutes, Integer workedMinutes, String leaveStatus, String leaveReason, String addedBy) {}
  record Profile(Summary user, long revision, Details details, String feedback, OffsetDateTime submittedAt,
      OffsetDateTime reviewedAt, List<Shift> shifts) {}

  private static final String SUMMARY = """
      SELECT u.id,u.name,u.email,u.role,coalesce(p.status,'MISSING'),
        (SELECT count(*) FROM staff_shift s WHERE s.user_id=u.id AND s.leave_status='PENDING')
      FROM app_user u LEFT JOIN staff_profile p ON p.user_id=u.id
      WHERE u.role IN ('EMPLOYEE','SHIPPER') AND u.enabled
      """;
  private static final org.springframework.jdbc.core.RowMapper<Summary> ROW = (r,n) ->
      new Summary(r.getLong(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getInt(6));

  @GetMapping("/api/admin/staff")
  List<Summary> list() {
    return db.query(SUMMARY + " ORDER BY (p.status='PENDING') DESC NULLS LAST,6 DESC,u.name,u.id", ROW);
  }

  @GetMapping("/api/staff/me")
  Profile mine(@AuthenticationPrincipal CurrentUser actor) { return profile(actor.id()); }

  @GetMapping("/api/admin/staff/{id}")
  Profile profile(@PathVariable long id) {
    var user = db.query(SUMMARY + " AND u.id=?", ROW, id).stream().findFirst().orElseThrow(ApiException::missing);
    var shifts = db.query("""
        SELECT s.*, a.name AS added_by_name, greatest(0,floor(extract(epoch FROM
          ((clock_in AT TIME ZONE 'Asia/Ho_Chi_Minh')-(work_date+starts)))/60)) AS late,
          floor(extract(epoch FROM (clock_out-clock_in))/60)::int AS worked
        FROM staff_shift s LEFT JOIN app_user a ON a.id=s.added_by WHERE s.user_id=? ORDER BY work_date DESC, starts
        """, (r,n) -> new Shift(r.getLong("id"),r.getObject("work_date",LocalDate.class),
        r.getObject("starts",LocalTime.class),r.getObject("ends",LocalTime.class),r.getString("note"),
        r.getObject("clock_in",OffsetDateTime.class),r.getObject("clock_out",OffsetDateTime.class),
        r.getInt("late"),r.getObject("worked",Integer.class),r.getString("leave_status"),r.getString("leave_reason"),r.getString("added_by_name")),id);
    return db.query("SELECT * FROM staff_profile WHERE user_id=?", (r,n) ->
        new Profile(user,r.getLong("revision"),new Details(r.getObject("birth_date",LocalDate.class),
            r.getString("citizen_id"),r.getString("tax_code"),r.getString("bank_name"),r.getString("bank_account"),
            r.getString("account_holder"),r.getString("position_name"),r.getString("access_note")),
            r.getString("feedback"),r.getObject("submitted_at",OffsetDateTime.class),
            r.getObject("reviewed_at",OffsetDateTime.class),shifts),id).stream().findFirst()
        .orElse(new Profile(user,0,null,null,null,null,shifts));
  }

  // Assignments, profile decisions and schedule changes all lock the same user first.
  private String lock(long id) {
    return db.queryForList("""
        SELECT role FROM app_user WHERE id=? AND enabled AND role IN ('EMPLOYEE','SHIPPER') FOR UPDATE
        """,String.class,id).stream().findFirst().orElseThrow(ApiException::missing);
  }

  private static String clean(String value) { return value == null ? "" : value.strip(); }

  private void requireShift(long id) {
    if (!Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM staff_shift WHERE user_id=? AND work_date+ends >
            (clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')
            AND coalesce(leave_status,'') <> 'APPROVED' AND clock_out IS NULL)
        """,Boolean.class,id))) throw ApiException.bad("Cần đăng ký ít nhất một ca làm chưa kết thúc");
  }

  private ApiException stale() {
    return new ApiException(HttpStatus.CONFLICT,"Dữ liệu đã thay đổi. Vui lòng tải lại trước khi tiếp tục.");
  }

  @PutMapping("/api/staff/me")
  @Transactional
  Profile submit(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Submission input) {
    long id = actor.id();
    String role = lock(id);
    var d = input.details();
    if (!d.birthDate().isBefore(LocalDate.now(VN)) || d.birthDate().getYear() < 1900)
      throw ApiException.bad("Ngày sinh không hợp lệ");
    String duplicate = db.query("""
        SELECT CASE WHEN citizen_id=? THEN 'CCCD' ELSE 'Mã số thuế' END
        FROM staff_profile WHERE user_id<>? AND (citizen_id=? OR replace(tax_code,'-','')=?)
        LIMIT 1
        """,(r,i) -> r.getString(1),d.citizenId(),id,d.citizenId(),d.taxCode().replace("-",""))
        .stream().findFirst().orElse(null);
    if (duplicate!=null) throw new ApiException(HttpStatus.CONFLICT,duplicate+" đã được sử dụng trong hồ sơ khác");
    if (db.update("""
        INSERT INTO staff_profile(user_id,role,birth_date,citizen_id,tax_code,bank_name,bank_account,
          account_holder,position_name,access_note)
        VALUES (?,?,?,?,?,?,?,?,?,?)
        ON CONFLICT(user_id) DO UPDATE SET role=excluded.role,birth_date=excluded.birth_date,
          citizen_id=excluded.citizen_id,tax_code=excluded.tax_code,bank_name=excluded.bank_name,
          bank_account=excluded.bank_account,account_holder=excluded.account_holder,
          position_name=excluded.position_name,access_note=excluded.access_note,
          status='PENDING',reviewed_by=NULL,reviewed_at=NULL,feedback=NULL,submitted_at=now(),
          revision=staff_profile.revision+1 WHERE staff_profile.revision=?
        """,id,role,d.birthDate(),d.citizenId(),d.taxCode(),d.bankName().strip(),d.bankAccount(),
        d.accountHolder().strip(),d.position().strip(),clean(d.accessNote()),input.revision()) != 1) throw stale();
    if (input.shift()!=null) register(id,input.shift());
    requireShift(id);
    return profile(id);
  }

  @PostMapping("/api/admin/staff/{id}/review")
  @Transactional
  Profile review(@PathVariable long id, @AuthenticationPrincipal CurrentUser admin, @Valid @RequestBody Decision decision) {
    String role = lock(id);
    if (!decision.approve() && clean(decision.feedback()).isEmpty()) throw ApiException.bad("Hãy ghi lý do cần bổ sung");
    if (decision.approve()) requireShift(id);
    if (db.update("""
        UPDATE staff_profile SET status=?,feedback=?,reviewed_by=?,reviewed_at=now(),revision=revision+1
        WHERE user_id=? AND role=? AND revision=? AND (status='PENDING' OR (status='APPROVED' AND NOT ?))
        """,decision.approve() ? "APPROVED" : "RETURNED",clean(decision.feedback()),admin.id(),id,role,
        decision.revision(),decision.approve())!=1) throw stale();
    return profile(id);
  }

  @PostMapping("/api/staff/me/shifts")
  @Transactional
  Profile add(@AuthenticationPrincipal CurrentUser actor, @Valid @RequestBody Registration shift) {
    lock(actor.id());
    if (db.update("UPDATE staff_profile SET revision=revision+1 WHERE user_id=?",actor.id())!=1)
      throw ApiException.bad("Hãy gửi hồ sơ trước khi đăng ký thêm ca");
    register(actor.id(),shift);
    return profile(actor.id());
  }

  /** Admin exception to the weekly deadline, for approved staff who agreed to the extra work. */
  @PostMapping("/api/admin/staff/{id}/shifts")
  @Transactional
  Profile addExtra(@AuthenticationPrincipal CurrentUser admin, @PathVariable long id, @Valid @RequestBody ExtraShifts s) {
    String role = lock(id);
    if (db.update("UPDATE staff_profile SET revision=revision+1 WHERE user_id=? AND role=? AND status='APPROVED'",id,role)!=1)
      throw ApiException.bad("Chỉ thêm ca bổ sung cho nhân sự đã được duyệt hồ sơ");
    var days = s.dates().stream().distinct().sorted().toList();
    if (days.size()!=s.dates().size()) throw ApiException.bad("Các ngày bổ sung không được trùng nhau");
    if (days.get(days.size()-1).getYear()>9999) throw ApiException.bad("Ngày làm không hợp lệ");
    requireHours(s.starts(),s.ends());
    if (!days.get(0).atTime(s.starts()).isAfter(LocalDateTime.now(VN)))
      throw ApiException.bad("Ca bổ sung phải bắt đầu sau thời điểm hiện tại");
    requireFree(id,days,s.starts(),s.ends());
    for (var date : days)
      db.update("INSERT INTO staff_shift(user_id,work_date,starts,ends,note,added_by) VALUES (?,?,?,?,?,?)",
          id,date,s.starts(),s.ends(),clean(s.reason()),admin.id());
    return profile(id);
  }

  private static void requireHours(LocalTime starts, LocalTime ends) {
    if (!starts.isBefore(ends) || starts.getSecond()!=0 || ends.getSecond()!=0
        || starts.getNano()!=0 || ends.getNano()!=0)
      throw ApiException.bad("Chọn giờ bắt đầu trước giờ kết thúc, theo giờ và phút");
  }

  private void requireFree(long id, List<LocalDate> days, LocalTime starts, LocalTime ends) {
    for (var date : days)
      if (Boolean.TRUE.equals(db.queryForObject("""
          SELECT EXISTS(SELECT 1 FROM staff_shift WHERE user_id=? AND work_date=? AND starts<? AND ends>?)
          """,Boolean.class,id,date,ends,starts)))
        throw ApiException.bad("Trùng giờ với ca đã có ngày "+date.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")));
  }

  private void register(long id, Registration s) {
    var days = s.dates().stream().distinct().sorted().toList();
    var monday = days.get(0).with(DayOfWeek.MONDAY);
    if (days.size()!=s.dates().size() || days.get(days.size()-1).getYear()>9999 || days.get(days.size()-1).isAfter(monday.plusDays(6)))
      throw ApiException.bad("Chọn ít nhất 5 ngày khác nhau trong cùng tuần từ thứ Hai đến Chủ nhật");
    if (monday.isBefore(LocalDate.now(VN).plusWeeks(1)))
      throw ApiException.bad("Cần đăng ký trước ngày thứ Hai của tuần làm việc ít nhất 7 ngày");
    requireHours(s.starts(),s.ends());
    if (Boolean.TRUE.equals(db.queryForObject("""
        SELECT EXISTS(SELECT 1 FROM staff_shift WHERE user_id=? AND work_date BETWEEN ? AND ?
          AND added_by IS NULL)
        """,Boolean.class,id,monday,monday.plusDays(6))))
      throw ApiException.bad("Tuần này đã đăng ký, không thể thay đổi hoặc rút lịch");
    requireFree(id,days,s.starts(),s.ends());
    for (var date : days)
      db.update("INSERT INTO staff_shift(user_id,work_date,starts,ends,note) VALUES (?,?,?,?,?)",
          id,date,s.starts(),s.ends(),clean(s.note()));
  }

  @PostMapping("/api/staff/me/shifts/{shiftId}/leave")
  @Transactional
  Profile leave(@AuthenticationPrincipal CurrentUser actor,@PathVariable long shiftId,@Valid @RequestBody Leave leave) {
    lock(actor.id());
    if (db.update("""
        UPDATE staff_shift SET leave_status='PENDING', leave_reason=?
        WHERE id=? AND user_id=? AND clock_in IS NULL AND leave_status IS NULL
          AND work_date+ends > (clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh')
        """,leave.reason().strip(),shiftId,actor.id())!=1) throw stale();
    db.update("UPDATE staff_profile SET revision=revision+1 WHERE user_id=?",actor.id());
    return profile(actor.id());
  }

  @PostMapping("/api/admin/staff/{id}/shifts/{shiftId}/leave")
  @Transactional
  Profile decideLeave(@AuthenticationPrincipal CurrentUser admin,@PathVariable long id,
      @PathVariable long shiftId,@Valid @RequestBody LeaveDecision decision) {
    lock(id);
    if (db.update("""
        UPDATE staff_shift SET leave_status=?,leave_reviewer=?
        WHERE user_id=? AND id=? AND leave_status='PENDING' AND clock_in IS NULL
        """,decision.approve() ? "APPROVED" : "REJECTED",admin.id(),id,shiftId)!=1) throw stale();
    db.update("UPDATE staff_profile SET revision=revision+1 WHERE user_id=?",id);
    return profile(id);
  }

  @PostMapping("/api/staff/me/shifts/{shiftId}/{action:in|out}")
  @Transactional
  Profile clock(@AuthenticationPrincipal CurrentUser actor,@PathVariable long shiftId,@PathVariable String action) {
    lock(actor.id());
    if (db.update("in".equals(action) ? """
        UPDATE staff_shift SET clock_in=clock_timestamp(),
          leave_status=CASE WHEN leave_status='PENDING' THEN NULL ELSE leave_status END,
          leave_reason=CASE WHEN leave_status='PENDING' THEN NULL ELSE leave_reason END WHERE id=? AND user_id=?
          AND user_id IN (SELECT id FROM eligible_staff) AND clock_in IS NULL
          AND coalesce(leave_status,'') <> 'APPROVED'
          AND (clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh') >= work_date+starts
          AND (clock_timestamp() AT TIME ZONE 'Asia/Ho_Chi_Minh') < work_date+ends
          AND NOT EXISTS(SELECT 1 FROM staff_shift other WHERE other.user_id=staff_shift.user_id
            AND other.clock_in IS NOT NULL AND other.clock_out IS NULL)
        """ : """
        UPDATE staff_shift SET clock_out=clock_timestamp() WHERE id=? AND user_id=?
          AND user_id IN (SELECT id FROM eligible_staff) AND clock_in IS NOT NULL AND clock_out IS NULL
        """,shiftId,actor.id())!=1) throw ApiException.bad("Kiểm tra giờ làm, trạng thái duyệt và ca chưa chấm ra");
    return profile(actor.id());
  }
}
