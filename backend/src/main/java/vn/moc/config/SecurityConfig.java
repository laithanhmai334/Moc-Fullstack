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
  static final String SEPAY_IPN = "/api/payments/sepay/ipn";
  static final String SEPAY_VA_WEBHOOK = "/api/payments/sepay/va-webhook";
  static final String SKIN_PHOTO_RELAY = "/api/internal/skin-photo/quality";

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
  SecurityFilterChain chain(HttpSecurity http, AuthFilter filter,
      @Value("${moc.cookie-secure}") boolean secure,
      @Value("${springdoc.api-docs.enabled:true}") boolean apiDocsEnabled) throws Exception {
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
                    .ignoringRequestMatchers(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SEPAY_IPN),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SEPAY_VA_WEBHOOK),
                        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, SKIN_PHOTO_RELAY)))
        .authorizeHttpRequests(
            a -> {
                if (apiDocsEnabled) {
                  a.requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**",
                      "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config").permitAll();
                }
                a.requestMatchers(
                        "/api/auth/csrf",
                        "/api/auth/login",
                        "/api/auth/register",
                        "/api/auth/password-reset",
                        "/api/auth/password-reset/confirm",
                        "/api/health")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/categories", "/api/skin-types", "/api/products", "/api/products/*", "/api/products/*/verified-reviews", "/api/product-images/*").permitAll()
                    .requestMatchers(HttpMethod.HEAD, "/api/categories", "/api/skin-types", "/api/products", "/api/products/*", "/api/products/*/verified-reviews", "/api/product-images/*").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/advertisements/current").permitAll()
                    .requestMatchers(HttpMethod.POST, SEPAY_IPN, SEPAY_VA_WEBHOOK, SKIN_PHOTO_RELAY).permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/payment-options", "/api/guest/orders", "/api/guest/orders/*",
                        "/api/guest/orders/*/notifications", "/api/guest/orders/*/sepay-va", "/api/guest/orders/*/sepay/*",
                        "/api/guest/orders/*/faults", "/api/guest/orders/*/disputes", "/api/guest/orders/*/disputes/*/evidence/*").permitAll()
                    .requestMatchers(HttpMethod.POST, "/api/orders/quote", "/api/guest/orders",
                        "/api/guest/orders/*/cancel", "/api/guest/orders/*/sepay",
                        "/api/guest/orders/*/faults/*/appeal", "/api/guest/orders/*/disputes", "/api/guest/orders/*/disputes/*/bank",
                        "/api/guest/orders/notifications/*/read", "/api/guest/orders/*/notifications/*/read",
                        "/api/guest/orders/notifications/read-all", "/api/guest/orders/*/notifications/read-all").permitAll()
                   .requestMatchers("/api/staff/me/payroll/**").hasAnyRole("SHIPPER","EMPLOYEE")
                   .requestMatchers("/api/staff/**").hasAnyRole("PENDING_STAFF","SHIPPER","EMPLOYEE")
                   .requestMatchers("/api/admin/staff/**","/api/admin/finance/**","/api/admin/promotions/**",
                        "/api/admin/purchases/**","/api/admin/partners/**").hasRole("ADMIN")
                   .requestMatchers("/api/notifications/**","/api/orders/*/delivery","/api/orders/*/delivery/photo")
                       .hasAnyRole("CUSTOMER","ADMIN","EMPLOYEE","SHIPPER")
                   .requestMatchers("/api/shipper/**").hasRole("SHIPPER")
                   .requestMatchers("/api/admin/cod-limits/**", "/api/admin/shipper-payroll/**", "/api/admin/employees/**",
                        "/api/admin/orders/*/disputes/*/decision", "/api/admin/orders/*/disputes/*/refund",
                        "/api/admin/orders/*/cancel", "/api/admin/orders/*/confirm-payment",
                        "/api/admin/orders/*/cod-handover/**", "/api/admin/orders/*/sepay-va/external-refund",
                        "/api/admin/orders/*/sepay-va/reconcile",
                        "/api/admin/delivery/users/*/shipper").hasRole("ADMIN")
                   .requestMatchers(HttpMethod.PATCH, "/api/admin/exchanges/*").hasRole("ADMIN")
                   .requestMatchers("/api/admin/**").hasAnyRole("ADMIN", "EMPLOYEE")
                    .anyRequest()
                    .authenticated();
            })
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
