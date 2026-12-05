package vn.moc.auth;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
@Configuration
@EnableScheduling
public class SessionExpiryCleanup {
 private final AuthRepository repo;
 public SessionExpiryCleanup(AuthRepository repo){this.repo=repo;}
 @Scheduled(fixedDelay=60000)
 public void cleanup(){repo.cleanupExpired();}
}
