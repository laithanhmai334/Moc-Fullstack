import java.util.*;
class Study {
 record Product(long id,long categoryId,int stock,long price,String ingredients,String skins){}
 record SkinProfile(String skin,long budget,String avoid,Long categoryId){}
 final List<Product> data=new ArrayList<>();
 List<Product> all(boolean hidden){return data;}
 final Study products=this;
 public static void main(String[] args){
  Study s=new Study();
  for(int i=1;i<=15;i++) s.data.add(new Product(i,i==6||i>=14?2:1,i==2?0:1,i==3?180001:180000,i==4?"Water, PARFUM ":i==7?"Fragrance":"Water",i==5?"dry":"oily"));
  Collections.reverse(s.data);
  for(var p:List.of(new SkinProfile("oily",180000,"parfum",null),new SkinProfile("oily",179999,"parfum",null),new SkinProfile("dry",180000,"parfum",null),new SkinProfile("oily",180000,"parfum",2L),new SkinProfile("oily",180000,"parfum,fragrance",null),new SkinProfile("oily",180001,"",null)))
    System.out.println(p+" => "+s.suggest(p).stream().map(m->m.product.id()+"/"+m.score).toList());
 }public record Match(Product product, int score, List<String> reasons) {}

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

