package vn.moc.admin;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import vn.moc.auth.CurrentUser;
import vn.moc.staff.StaffExit;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import vn.moc.common.ApiException;

@RestController
@RequestMapping("/api/admin/employees")
class EmployeeController {
  record Customer(long id, String name, String email) {}
  record Employee(long id, String name, String email, boolean enabled, String status,
                  String position, String citizenIdLast4) {}
  record Grant(@NotBlank @Email @Size(max=254) String email) {}
  private final JdbcTemplate db;

  private final StaffExit exits;

  EmployeeController(JdbcTemplate db, StaffExit exits) {
    this.exits = exits;
    this.db = db;
  }

  @GetMapping
  List<Employee> list() {
    return db.query("""
        SELECT u.id,u.name,u.email,u.enabled,coalesce(p.status,'MISSING'),p.position_name,right(p.citizen_id,4)
        FROM app_user u LEFT JOIN staff_profile p ON p.user_id=u.id AND p.role=u.role
        WHERE u.role='EMPLOYEE' ORDER BY u.id DESC
        """, (rs,n) -> new Employee(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getBoolean(4),
            rs.getString(5),rs.getString(6),rs.getString(7)));
  }

  @GetMapping("/customers")
  List<Customer> customers(@RequestParam(defaultValue="") String q, @RequestParam(defaultValue="0") int page) {
    if (page < 0 || q.length() > 254) throw ApiException.bad("Tìm kiếm không hợp lệ");
    return db.query("""
        SELECT id,name,email FROM app_user WHERE enabled AND role='CUSTOMER'
          AND (strpos(lower(name),lower(?))>0 OR strpos(lower(email),lower(?))>0)
        ORDER BY id DESC LIMIT 26 OFFSET ?
        """, (rs,n) -> new Customer(rs.getLong(1),rs.getString(2),rs.getString(3)),
        q.strip(),q.strip(),25L*page);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void grant(@Valid @RequestBody Grant request) {
    var ids = db.query("""
        UPDATE app_user SET role='EMPLOYEE' WHERE lower(email)=lower(?) AND enabled AND role='CUSTOMER'
        RETURNING id
        """, (rs, n) -> rs.getLong(1), request.email().strip());
    if (ids.isEmpty()) throw ApiException.bad("Cần tài khoản khách hàng đang hoạt động");
    db.update("DELETE FROM auth_session WHERE user_id=?", ids.get(0));
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Transactional
  void revoke(@PathVariable long id, @AuthenticationPrincipal CurrentUser admin) {
    exits.finish(id,admin.id(),true);
  }
}
