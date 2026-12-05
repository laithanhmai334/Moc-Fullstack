package vn.moc.auth;

public record CurrentUser(long id, String email, String name, String role) {}
