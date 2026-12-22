package vn.moc.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
import vn.moc.delivery.ShipperPayrollService;
import vn.moc.delivery.ShipperPayrollView;

@RestController
@RequestMapping("/api/admin/finance")
class FinanceController {
  private final JdbcTemplate db;
  private final ShipperPayrollService payroll;
  FinanceController(JdbcTemplate db, ShipperPayrollService payroll) {
    this.db=db;
    this.payroll=payroll;
  }

  record Expense(@NotNull UUID requestKey, @NotNull LocalDate incurred, @NotBlank @Size(max=100) String category,
      @Positive @Max(1000000000000L) long amount,@NotNull @Size(max=500) String note) {}
  record Report(long sales,long costs,long wages,long unpaidWages,long expenses,long net,
      long payable,long overdue,long codDue,long estimatedLines,List<Map<String,Object>> entries) {}

  @PostMapping("/expenses")
  @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
  void create(@RequestBody @Valid Expense e,@AuthenticationPrincipal CurrentUser user) {
    db.update("""
        INSERT INTO operating_expense(request_key,incurred,category,amount,note,created_by)
        VALUES(?,?,?,?,?,?) ON CONFLICT DO NOTHING
        """,e.requestKey(),e.incurred(),e.category().trim(),e.amount(),e.note().trim(),user.id());
  }

  @GetMapping
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  Report report(@RequestParam String month) {
    if(!month.matches("[12][0-9]{3}-(0[1-9]|1[0-2])")) throw ApiException.bad("Tháng không hợp lệ");
    var period=YearMonth.parse(month);
    var start=period.atDay(1);
    var end=start.plusMonths(1);
    var zone=ZoneId.of("Asia/Ho_Chi_Minh");
    var lo=start.atStartOfDay(zone).toOffsetDateTime();
    var hi=end.atStartOfDay(zone).toOffsetDateTime();
    var sales=db.queryForObject("""
        SELECT coalesce(sum(o.total-least(o.total,greatest(0,o.total-v.paid_amount+v.refunded_amount))),0)
        FROM shop_order o LEFT JOIN sepay_va_order v ON v.order_id=o.id AND v.paid_amount>0
        WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<?
        """,Long.class,lo,hi);
    var costs=db.queryForObject("""
        SELECT coalesce(sum(coalesce(i.line_cost,p.cost_price*i.quantity)),0),count(*) FILTER(WHERE i.line_cost IS NULL)
        FROM order_item i JOIN shop_order o ON o.id=i.order_id JOIN product p ON p.id=i.product_id
        WHERE o.status='DELIVERED' AND o.delivered_at>=? AND o.delivered_at<?
        """,(r,n)->new long[]{r.getLong(1),r.getLong(2)},lo,hi);
    var payments=payroll.all(month);
    long wages=payments.stream().mapToLong(ShipperPayrollView::totalPay).sum();
    long unpaid=payments.stream().filter(p->p.paidAt()==null).mapToLong(ShipperPayrollView::totalPay).sum();
    var entries=db.queryForList("""
        SELECT id,incurred::text AS incurred,category,amount,note FROM operating_expense
        WHERE incurred>=? AND incurred<? ORDER BY incurred DESC,id DESC
        """,start,end);
    long expenses=entries.stream().mapToLong(e->((Number)e.get("amount")).longValue()).sum();
    var debt=db.queryForObject("""
        SELECT coalesce(sum(total-paid),0),coalesce(sum(total-paid) FILTER(WHERE due_date<?),0)
        FROM (%s WHERE o.receipt_id IS NOT NULL) balances
        """.formatted(PurchaseController.SUMMARY),(r,n)->new long[]{r.getLong(1),r.getLong(2)},Inventory.today());
    long cod=db.queryForObject("""
        SELECT coalesce(sum(greatest(0,d.cod_collected-coalesce(e.amount,0))),0)
        FROM order_delivery d JOIN shop_order o ON o.id=d.order_id
        LEFT JOIN LATERAL (SELECT status,amount FROM cod_handover_event WHERE order_id=d.order_id
          AND status<>'SUBMITTED' ORDER BY revision DESC LIMIT 1) e ON TRUE
        WHERE d.status='DELIVERED' AND o.status='DELIVERED' AND d.cod_collected>0
          AND coalesce(e.status,'PENDING') NOT IN ('ADJUSTED','RECEIVED')
        """,Long.class);
    return new Report(sales,costs[0],wages,unpaid,expenses,sales-costs[0]-wages-expenses,
        debt[0],debt[1],cod,costs[1],entries);
  }
}
