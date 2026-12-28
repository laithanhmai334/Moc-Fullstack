package vn.moc.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem.HttpMethod;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfig {
  private static final String CSRF_SCHEME = "csrfToken";
  private static final Set<HttpMethod> WRITE_METHODS =
      Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE);

  @Bean
  OpenAPI mocOpenApi() {
    return new OpenAPI()
        .info(new Info().title("Mộc API").version("1.0.0").description("""
            Tài liệu API Spring Boot của Mộc.

            Để thử yêu cầu ghi dữ liệu, chạy `GET /api/auth/csrf` rồi nhập giá trị `token`
            vào **Authorize**. Trình duyệt tự gửi cookie `XSRF-TOKEN`.

            Với API cần đăng nhập, chạy `POST /api/auth/login` bằng tài khoản thử nghiệm.
            Trình duyệt tự gửi cookie `MOC_AUTH` cho các yêu cầu tiếp theo.
            API quản trị và giao hàng yêu cầu đúng vai trò.
            """))
        .addServersItem(new Server().url("/"))
        .components(new Components().addSecuritySchemes(CSRF_SCHEME, new SecurityScheme()
            .type(SecurityScheme.Type.APIKEY)
            .in(SecurityScheme.In.HEADER)
            .name("X-XSRF-TOKEN")
            .description("Nhập giá trị token trả về từ GET /api/auth/csrf trong cùng trình duyệt.")));
  }

  @Bean
  OpenApiCustomizer documentCsrfRequirements() {
    return openApi -> openApi.getPaths().forEach((path, item) ->
        item.readOperationsMap().forEach((method, operation) -> {
          boolean serverCall = method == HttpMethod.POST
              && (path.equals(SecurityConfig.SEPAY_IPN) || path.equals(SecurityConfig.SEPAY_VA_WEBHOOK)
                  || path.equals(SecurityConfig.SKIN_PHOTO_RELAY));
          if (WRITE_METHODS.contains(method) && !serverCall) {
            operation.addSecurityItem(new SecurityRequirement().addList(CSRF_SCHEME));
          }
        }));
  }
}
