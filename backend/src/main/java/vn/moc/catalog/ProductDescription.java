package vn.moc.catalog;
import java.util.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;
import org.springframework.stereotype.Component;
import vn.moc.common.ApiException;
import vn.moc.media.CloudinaryProductImages;
@Component
public class ProductDescription {
 public record Value(String text,String format){}
 public Value normalize(String input,String format){
  if(input==null||input.isBlank()||input.length()>20000)throw ApiException.bad("Mô tả bắt buộc, tối đa 20.000 ký tự");
  if(format==null||format.isBlank()||format.equals("plain"))return new Value(input,"plain");
  if(!format.equals("html"))throw ApiException.bad("descriptionFormat phải là plain hoặc html");
  Safelist allow=new Safelist().addTags("p","br","strong","b","em","i","u","s","h2","h3","ul","ol","li","blockquote","span","a","img")
   .addAttributes("a","href","title").addProtocols("a","href","http","https","mailto")
   .addAttributes("img","src","alt","title")
   .addAttributes(":all","style");
  // Images may come from the local catalog or the product upload namespace.
  String clean=Jsoup.clean(input,"",allow,new Document.OutputSettings().prettyPrint(false));
  var doc=Jsoup.parseBodyFragment(clean);doc.outputSettings().prettyPrint(false);
  for(var el:doc.body().getAllElements()){
   String raw=el.attr("style");el.removeAttr("style");List<String> safe=new ArrayList<>();
   for(String rule:raw.split(";")){
    String[] pair=rule.split(":",2);if(pair.length!=2)continue;
    String key=pair[0].trim().toLowerCase(Locale.ROOT),v=pair[1].trim().replace("\"","").replace("'","");
    if(key.equals("font-family")&&Set.of("Arial","Georgia","Times New Roman","sans-serif").contains(v))safe.add("font-family:"+v);
    if(key.equals("font-size")&&Set.of("12px","14px","16px","18px","24px","32px").contains(v))safe.add("font-size:"+v);
    if(key.equals("text-align")&&Set.of("left","center","right","justify").contains(v))safe.add("text-align:"+v);
   }
   if(!safe.isEmpty())el.attr("style",String.join(";",safe));
   if(el.tagName().equals("img")){
    String src=el.attr("src");
    if(src.contains("..")||!(src.matches("/api/product-images/[0-9a-f-]{36}\\.png")
      ||src.matches("/images/[A-Za-z0-9_./-]+")||CloudinaryProductImages.isUploadedImageUrl(src)))el.remove();
   }
   if(el.tagName().equals("a"))el.attr("rel","noopener noreferrer nofollow");
  }
  String result=doc.body().html();
  if(doc.body().text().isBlank())throw ApiException.bad("Mô tả cần có nội dung chữ, không chỉ ảnh hoặc khoảng trắng");
  if(result.length()>20000)throw ApiException.bad("Mô tả sau chuẩn hóa vượt 20.000 ký tự");
  return new Value(result,"html");
 }
}
