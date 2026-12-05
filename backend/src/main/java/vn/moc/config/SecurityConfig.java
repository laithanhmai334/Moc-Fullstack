package vn.moc.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.csrf.*;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import vn.moc.auth.AuthFilter;

@Configuration
public class SecurityConfig {
  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  FilterRegistrationBean<AuthFilter> filterRegistration(AuthFilter filter) {
    var bean = new FilterRegistrationBean<>(filter);
    bean.setEnabled(false);
    return bean;
  }

  @Bean
  SecurityFilterChain chain(HttpSecurity http, AuthFilter filter, @Value("${moc.cookie-secure}") boolean secure) throws Exception {
    var csrfCookies = new CookieCsrfTokenRepository();
    csrfCookies.setCookieCustomizer(cookie -> cookie.httpOnly(true).secure(secure).sameSite("Lax"));
    return http
        // Each request verifies the JWT and resolves its server-side session.
        // Disable implicit session-auth strategies; otherwise they rotate CSRF on every cookie-auth
        // request.
        .sessionManagement(s -> s.disable())
        .requestCache(c -> c.disable())
        .securityContext(c -> c.securityContextRepository(new NullSecurityContextRepository()))
        .csrf(
            c ->
                c.csrfTokenRepository(csrfCookies)
                    .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                    .ignoringRequestMatchers(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/payments/sepay/ipn"),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/payments/sepay/va-webhook")))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(
                        "/api/auth/csrf",
                        "/api/auth/login",
                        "/api/auth/register",
                        "/api/health")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/categories", "/api/skin-types", "/api/products", "/api/products/*", "/api/products/*/verified-reviews", "/api/product-images/*").permitAll()
                    .requestMatchers(HttpMethod.HEAD, "/api/categories", "/api/skin-types", "/api/products", "/api/products/*", "/api/products/*/verified-reviews", "/api/product-images/*").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/advertisements/current").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/payments/sepay/ipn", "/api/payments/sepay/va-webhook").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/payment-options", "/api/guest/orders", "/api/guest/orders/*",
                        "/api/guest/orders/*/sepay-va", "/api/guest/orders/*/sepay/*").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/orders/quote", "/api/guest/orders",
                        "/api/guest/orders/*/cancel", "/api/guest/orders/*/sepay").permitAll()
                   .requestMatchers("/api/shipper/**").hasRole("SHIPPER")
                   .requestMatchers("/api/admin/**")
                    .hasRole("ADMIN")
                    .anyRequest()
                    .authenticated())
        .exceptionHandling(
            e ->
                e.authenticationEntryPoint(
                        (q, r, x) -> {
                          r.setStatus(401);
                          r.setContentType("application/json;charset=UTF-8");
                          r.getWriter().write("{\"message\":\"Vui lòng đăng nhập\"}");
                        })
                    .accessDeniedHandler(
                        (q, r, x) -> {
                          r.setStatus(403);
                          r.setContentType("application/json;charset=UTF-8");
                          r.getWriter()
                              .write(
                                  "{\"message\":\"Không có quyền hoặc phiên bảo mật hết hạn. Tải"
                                      + " lại trang.\"}");
                        }))
        .addFilterBefore(filter, UsernamePasswordAuthenticationFilter.class)
        .build();
  }
}
