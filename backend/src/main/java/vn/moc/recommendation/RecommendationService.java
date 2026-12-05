package vn.moc.recommendation;

import java.util.*;
import org.springframework.stereotype.Service;
import vn.moc.catalog.*;
import vn.moc.profile.SkinProfile;

@Service
public class RecommendationService {
  private final ProductRepository products;

  public RecommendationService(ProductRepository products) {
    this.products = products;
  }

  public record Match(Product product, int score, List<String> reasons) {}

  private Set<String> tokens(String text) {
    return new HashSet<>(
        Arrays.stream(text.toLowerCase(Locale.ROOT).split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList());
  }

  public List<Match> suggest(SkinProfile p) {
    var avoid = tokens(p.avoid());
    return products.all(false).stream()
      .filter(x -> p.categoryId() == null || x.categoryId() == p.categoryId())
        .filter(x -> x.stock() > 0 && x.price() <= p.budget())
        .filter(x -> Collections.disjoint(tokens(x.ingredients()), avoid))
        .map(
            x -> {
              int score = 10;
              var reasons = new ArrayList<String>();
              reasons.add("Trong ngân sách " + p.budget() + "₫");
              if (tokens(x.skins()).contains(p.skin().toLowerCase(Locale.ROOT))) {
                score += 60;
                reasons.add("Khớp loại da đã khai báo");
              }

              return new Match(x, score, reasons);
            })
        .filter(m -> m.score() > 10)
        .sorted(
            Comparator.comparingInt(Match::score)
                .reversed()
                .thenComparingLong(m -> m.product().id()))
        .limit(8)
        .toList();
  }
}
