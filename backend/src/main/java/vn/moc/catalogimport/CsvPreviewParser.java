package vn.moc.catalogimport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import org.apache.commons.csv.*;
import org.springframework.stereotype.Component;
import vn.moc.catalog.ProductDescription;
import vn.moc.catalog.CatalogOptions;
import vn.moc.catalogimport.ImportModels.PreviewRow;
import vn.moc.common.ApiException;
@Component
public class CsvPreviewParser {
 private final ObjectMapper mapper;private final DraftPayloadValidator validator;private final ProductDescription descriptions;
 private final CatalogOptions options;
 public CsvPreviewParser(ObjectMapper mapper,DraftPayloadValidator validator,ProductDescription descriptions,CatalogOptions options){this.mapper=mapper;this.validator=validator;this.descriptions=descriptions;this.options=options;}
 private static final Map<String,String> ALIASES=Map.of("categoryid","category_id","price","price_vnd","needs","needs_text","imageurl","image_url","descriptionformat","description_format");
 private static final Set<String> REQUIRED=Set.of("sku","name","description","skins","ingredients","image_url");
 private static final Set<String> OPTIONAL=Set.of("category_id","category_name","description_format","brand","stock","needs_text","bottle",
     "price_vnd","list_price_vnd","cost_price_vnd","discount_percent");
 public List<PreviewRow> parse(byte[] bytes){
  if(bytes.length==0||bytes.length>JsonlPreviewParser.MAX_BYTES)throw ApiException.bad("File phải có dữ liệu và tối đa 10 MiB");
  String text;
  try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();}
  catch(CharacterCodingException ex){throw ApiException.bad("CSV phải lưu dưới dạng UTF-8");}
  if(text.startsWith("\uFEFF"))text=text.substring(1);
  String header=text.lines().findFirst().orElse("");
  if(header.startsWith("sep="))throw ApiException.bad("Bỏ dòng sep= ở đầu file; dòng đầu phải là tên cột CSV mẫu");
  char delimiter=count(header,';')>count(header,',')?';':',';
  var format=CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true)
   .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).setAllowMissingColumnNames(false).setIgnoreEmptyLines(true).get();
  List<PreviewRow> rows=new ArrayList<>();Set<String> skus=new HashSet<>();
  var skinTypes = options.activeSkinNames();
  try(var parser=format.parse(new StringReader(text))){
   List<String> headers=parser.getHeaderNames();Map<String,Integer> columns=new LinkedHashMap<>();
   for(int i=0;i<headers.size();i++){
    String key=headers.get(i).trim().toLowerCase(Locale.ROOT);key=ALIASES.getOrDefault(key,key);
    if(columns.putIfAbsent(key,i)!=null)throw ApiException.bad("Cột trùng sau chuẩn hóa: "+key);
    if(!REQUIRED.contains(key)&&!OPTIONAL.contains(key))throw ApiException.bad("Cột không hỗ trợ: "+headers.get(i)+". Dùng CSV mẫu.");
   }
   var missing=new TreeSet<>(REQUIRED);missing.removeAll(columns.keySet());
   if(!missing.isEmpty())throw ApiException.bad("Thiếu cột bắt buộc: "+String.join(", ",missing));
   if(columns.containsKey("list_price_vnd") && !columns.containsKey("cost_price_vnd"))
     throw ApiException.bad("CSV cần cột cost_price_vnd khi dùng list_price_vnd");
   if(!columns.containsKey("list_price_vnd") && !columns.containsKey("price_vnd"))
     throw ApiException.bad("CSV cần cột list_price_vnd hoặc price_vnd");
   if(!columns.containsKey("category_id")&&!columns.containsKey("category_name"))throw ApiException.bad("CSV cần cột category_id hoặc category_name");
   for(CSVRecord row:parser){
    if(rows.size()>=JsonlPreviewParser.MAX_ROWS)throw ApiException.bad("Tối đa 2.000 sản phẩm mỗi file");
    var errors=new ArrayList<String>();var warnings=new ArrayList<String>();ObjectNode p=mapper.createObjectNode();
    if(row.size()!=headers.size())errors.add("Số ô khác số cột tiêu đề; kiểm tra dấu phân cách và dấu ngoặc kép");
    for(var col:columns.entrySet()){
     String value=col.getValue()<row.size()?row.get(col.getValue()):"";
     if(!col.getKey().equals("description")&&!col.getKey().equals("ingredients"))value=value.trim();
     p.put(col.getKey(),value);
    }
    if(p.path("stock").asText().isBlank())p.put("stock",0);
    if(p.path("discount_percent").asText().isBlank())p.put("discount_percent",0);
    if(p.path("needs_text").asText().isBlank())p.put("needs_text","Chăm sóc da");
    if(p.path("bottle").asText().isBlank())p.put("bottle","green");
    for(String key:List.of("category_id","price_vnd","list_price_vnd","cost_price_vnd","discount_percent","stock")){
     if(!p.has(key))continue;
     String value=p.path(key).asText("");
     if(key.equals("category_id")&&value.isBlank()){p.remove(key);continue;}
     try{if(!value.matches("[0-9]+"))throw new NumberFormatException();p.put(key,Long.parseLong(value));}
     catch(NumberFormatException ex){errors.add(key+" phải là số nguyên, không dùng dấu chấm/phẩy phân cách hàng nghìn");}
    }
    String sku=p.path("sku").asText();if(!skus.add(sku))errors.add("SKU trùng trong file: "+sku);
    String skins=p.path("skins").asText();
    var parts=Arrays.stream(skins.split(",",-1)).map(String::trim).toList();
    if(parts.stream().anyMatch(s->!skinTypes.contains(s)))errors.add("skins cần dùng loại da đang hoạt động, cách nhau dấu phẩy");
    p.put("skins",String.join(",",new LinkedHashSet<>(parts)));
    p.put("description_raw",p.path("description").asText());
    try{
     var description=descriptions.normalize(p.path("description").asText(),p.path("description_format").asText("plain"));
     p.put("description",description.text());p.put("description_format",description.format());
    }catch(ApiException ex){errors.add(ex.getMessage());}
    errors.addAll(validator.errors(p));
    if(p.path("brand").asText().length()>150)errors.add("brand tối đa 150 ký tự");
    p.put("source","admin:csv");p.put("source_key","csv:"+sha(sku));
    p.put("active",false);p.put("review_status","DRAFT");p.put("category_source",p.path("category_name").asText());
    warnings.add("Ảnh phải có sẵn tại image_url; CSV không tải file ảnh. Sản phẩm chỉ được tạo sau bước Tạo sản phẩm.");
    rows.add(new PreviewRow((int)row.getRecordNumber()+1,p.path("name").asText(),errors.isEmpty(),List.copyOf(errors),List.copyOf(warnings),p));
   }
  }catch(IOException|UncheckedIOException|IllegalArgumentException ex){throw ApiException.bad("CSV không hợp lệ: kiểm tra header, dấu ngoặc kép và bản ghi gần #"+(rows.size()+2));}
  if(rows.isEmpty())throw ApiException.bad("CSV không có sản phẩm");return List.copyOf(rows);
 }
 private static int count(String s,char delimiter){boolean quote=false;int n=0;for(char c:s.toCharArray()){if(c=='"')quote=!quote;else if(!quote&&c==delimiter)n++;}return n;}
 private static String sha(String sku){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sku.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}}
}
