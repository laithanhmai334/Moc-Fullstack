package vn.moc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(
    exclude =
        org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration
            .class)
public class MocApplication {
  public static void main(String[] args) {
    SpringApplication.run(MocApplication.class, args);
  }
}
