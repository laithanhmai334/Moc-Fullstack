package vn.moc.aftersale;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;

@RestController
public class AfterSaleController {
  private final AfterSaleService service;
  public AfterSaleController(AfterSaleService service){this.service=service;}
  public record Review(@Positive long productId,@Min(1) @Max(5) int rating,@NotBlank @Size(max=2000) String content){}
  @GetMapping("/api/orders/{id}/after-sale")
  Map<String,Object> one(@PathVariable long id,@AuthenticationPrincipal CurrentUser u){return service.read(id,u);}
  @PostMapping("/api/orders/{id}/reviews")
  Map<String,Object> review(@PathVariable long id,@AuthenticationPrincipal CurrentUser u,@Valid @RequestBody Review p){service.review(id,p.productId(),u,p.rating(),p.content());return service.read(id,u);}
  @GetMapping("/api/products/{id}/verified-reviews")
  List<AfterSaleService.VerifiedReview> reviews(@PathVariable long id,@RequestParam(defaultValue="0") int page){return service.reviews(id,page);}
  @GetMapping("/api/products/{id}/review-eligibility")
  AfterSaleService.ReviewEligibility reviewEligibility(@PathVariable long id, @AuthenticationPrincipal CurrentUser user) {
    return service.reviewEligibility(id, user);
  }
}
