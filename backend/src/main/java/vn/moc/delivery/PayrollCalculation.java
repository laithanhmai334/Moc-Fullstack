package vn.moc.delivery;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

public final class PayrollCalculation {
  static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  public enum Mode { FIXED, MONTHLY, DAILY, HOURLY }

  public record Terms(@NotNull Mode mode,
      @Min(0) @Max(10000000) long pickupRate, @Min(0) @Max(10000000) long replacementRate,
      @Min(0) @Max(10000000) long overtimeRate, @Min(0) @Max(44640) int approvedMinutes,
      @Min(0) @Max(1000000000) long kpiBonus, @Min(0) @Max(1000000000) long allowance,
      boolean paidLeave, @Size(max=500) String note,
      @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal commissionPercent) {
    public Terms {
      if (commissionPercent == null) commissionPercent = BigDecimal.ZERO;
    }
    Terms withCommission(BigDecimal percent) {
      return new Terms(mode,pickupRate,replacementRate,overtimeRate,approvedMinutes,kpiBonus,allowance,paidLeave,note,percent);
    }
    static Terms defaults(Mode mode) {
      return new Terms(mode, 0, 0, 0, 0, 0, 0, false, "", BigDecimal.ZERO);
    }
    Terms recurring() {
      return new Terms(mode, pickupRate, replacementRate, overtimeRate, 0, 0, allowance, paidLeave, "", commissionPercent);
    }
  }

  public record Task(String kind, long orderId, Long exchangeId, String completedAt, long amount) {}
  public record Shift(String date, String starts, String ends, String status, int planned, int regular,
      int late, int extra) {
    static Shift of(LocalDate day, LocalTime from, LocalDateTime end, OffsetDateTime in, OffsetDateTime out,
        String leave, LocalDateTime now) {
      var start = day.atTime(from);
      // PostgreSQL permits 24:00. Keep the next day's midnight for minute calculations.
      String endLabel = end.toLocalDate().equals(day) ? end.toLocalTime().toString() : "24:00";
      int planned = minutes(start, end);
      String state = "APPROVED".equals(leave) ? "LEAVE" : "PENDING".equals(leave) ? "PENDING"
          : in == null ? (now.isBefore(end) ? "UPCOMING" : "ABSENT") : out == null ? "OPEN" : "DONE";
      var began = in == null ? start : in.atZoneSameInstant(VIETNAM).toLocalDateTime();
      var finished = out == null ? began : out.atZoneSameInstant(VIETNAM).toLocalDateTime();
      int regular = minutes(began.isBefore(start) ? start : began, finished.isAfter(end) ? end : finished);
      // Only same-day minutes after this shift can be submitted for overtime approval.
      int extra = minutes(end, finished.isAfter(day.plusDays(1).atStartOfDay())
          ? day.plusDays(1).atStartOfDay() : finished);
      return new Shift(day.toString(), from.toString(), endLabel, state, planned,
          regular, Math.min(planned, minutes(start, began)), extra);
    }

    private static int minutes(LocalDateTime a, LocalDateTime b) {
      return (int) Math.max(0, ChronoUnit.MINUTES.between(a, b));
    }
  }

  public record Breakdown(int days, int regularMinutes, int lateMinutes, int absences, int extraMinutes,
      int pending, long scheduledPay, long timePay, long overtimePay, long taskPay, List<Shift> shifts,
      List<Task> tasks, boolean legacy, long salesRevenue, long commissionPay) {}

  private static class Day {
    int planned;
    int credited;
  }

  static Breakdown calculate(Terms terms, long base, List<Shift> shifts, List<Task> tasks, long sales) {
    Map<String,Day> dates = new LinkedHashMap<>();
    Set<String> worked = new HashSet<>();
    int regular = 0, late = 0, absent = 0, extra = 0, pending = 0;
    for (var s : shifts) {
      var day = dates.computeIfAbsent(s.date(), key -> new Day());
      day.planned += s.planned();
      day.credited += s.status().equals("LEAVE") && terms.paidLeave() ? s.planned() : s.regular();
      if (s.regular() > 0) worked.add(s.date());
      if (s.status().equals("ABSENT")) absent++;
      if (s.status().equals("PENDING") || s.status().equals("OPEN")) pending++;
      regular += s.regular();
      late += s.late();
      extra += s.extra();
    }
    int planned = dates.values().stream().mapToInt(d -> d.planned).sum();
    int credited = dates.values().stream().mapToInt(d -> d.credited).sum();
    long scheduled = switch (terms.mode()) {
      case FIXED, MONTHLY -> base;
      case DAILY -> base * dates.size();
      case HOURLY -> prorate(base, planned, 60);
    };
    long time = switch (terms.mode()) {
      case FIXED -> base;
      case MONTHLY -> prorate(base, credited, planned);
      case DAILY -> dates.values().stream().mapToLong(d -> prorate(base, d.credited, d.planned)).sum();
      case HOURLY -> prorate(base, credited, 60);
    };
    long overtime = prorate(terms.overtimeRate(), Math.min(terms.approvedMinutes(), extra), 60);
    long taskPay = tasks.stream().mapToLong(Task::amount).sum();
    return new Breakdown(worked.size(), regular, late, absent, extra, pending, scheduled, time, overtime,
        taskPay, List.copyOf(shifts), List.copyOf(tasks), false, sales,
        terms.commissionPercent().multiply(BigDecimal.valueOf(sales)).movePointLeft(2)
            .setScale(0,RoundingMode.HALF_UP).longValueExact());
  }

  private static long prorate(long amount, int minutes, int divisor) {
    return divisor == 0 ? 0 : BigDecimal.valueOf(amount * minutes)
        .divide(BigDecimal.valueOf(divisor), 0, RoundingMode.HALF_UP).longValueExact();
  }

  private PayrollCalculation() {}
}
