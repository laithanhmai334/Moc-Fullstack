$source=Get-Content backend/src/main/java/vn/moc/recommendation/RecommendationService.java -Raw -Encoding utf8
$body=$source.Substring($source.IndexOf('public record Match'))
$head=@'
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
 }
'@
Set-Content outputs/LuanVanMoc/work/Study.java ($head+$body) -Encoding utf8NoBOM
& 'C:/Program Files/Java/jdk-21/bin/java.exe' '-XX:-UsePerfData' 'outputs/LuanVanMoc/work/Study.java' | Tee-Object outputs/LuanVanMoc/work/results.txt
