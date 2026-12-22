package vn.moc.auth;

public record CurrentUser(long id, String email, String name, String role, boolean eligible) {
  public CurrentUser(long id, String email, String name, String role) {
    this(id, email, name, role, !"SHIPPER".equals(role) && !"EMPLOYEE".equals(role));
  }
}
