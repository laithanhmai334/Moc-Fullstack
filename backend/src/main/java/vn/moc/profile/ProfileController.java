package vn.moc.profile;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
import vn.moc.recommendation.RecommendationService;

@RestController
public class ProfileController {
  private final ProfileRepository repo;
  private final RecommendationService recommendations;

  public ProfileController(ProfileRepository repo, RecommendationService recommendations) {
    this.repo = repo;
    this.recommendations = recommendations;
  }

  @GetMapping("/api/profile")
  SkinProfile get(@AuthenticationPrincipal CurrentUser u) {
    return repo.get(u.id());
  }

  @PutMapping("/api/profile")
  SkinProfile save(@AuthenticationPrincipal CurrentUser u, @Valid @RequestBody SkinProfile p) {
    return repo.save(u.id(), p);
  }

  @GetMapping("/api/recommendations")
  List<RecommendationService.Match> suggest(@AuthenticationPrincipal CurrentUser u) {
    return recommendations.suggest(repo.get(u.id()));
  }
}
