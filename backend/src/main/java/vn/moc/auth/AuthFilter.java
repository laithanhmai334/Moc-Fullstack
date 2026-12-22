package vn.moc.auth;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AuthFilter extends OncePerRequestFilter {
  private final AuthService auth;
  private final AdminMfa mfa;

  public AuthFilter(AuthService auth, AdminMfa mfa) {
    this.auth = auth;
    this.mfa = mfa;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    if (req.getCookies() != null)
      for (var cookie : req.getCookies())
        if (cookie.getName().equals("MOC_AUTH")) {
          auth.resolve(cookie.getValue())
              .filter(session -> session.mfaVerified() || !mfa.needsVerification(session.user()))
              .map(AuthRepository.SessionUser::user)
              .ifPresent(
                  user ->
                      SecurityContextHolder.getContext()
                          .setAuthentication(
                              new UsernamePasswordAuthenticationToken(
                                  user,
                                  null,
                                  List.of(new SimpleGrantedAuthority(user.eligible() ? "ROLE_" + user.role() : "ROLE_PENDING_STAFF")))));
        }
    chain.doFilter(req, res);
  }
}
