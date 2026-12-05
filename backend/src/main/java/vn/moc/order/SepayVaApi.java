package vn.moc.order;
import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.stereotype.Component;
@Component
public class SepayVaApi {
 private final SepayVaConfig cfg;private final ObjectMapper json;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
 public SepayVaApi(SepayVaConfig cfg,ObjectMapper json){this.cfg=cfg;this.json=json;}
 public static class Failure extends RuntimeException{public final int status;public Failure(int s){super("SePay HTTP "+s);status=s;}}
 public JsonNode call(String method,String path,Map<String,Object> body,String key){
  // Fixed Sandbox host: no configurable redirect/host or browser-supplied identifiers.
  if(!path.matches("/[A-Za-z0-9/?=&_-]+"))throw new IllegalArgumentException("Invalid API path");
  try{
   var req=HttpRequest.newBuilder(URI.create("https://userapi-sandbox.sepay.vn/v2"+path)).timeout(Duration.ofSeconds(15))
    .header("Authorization","Bearer "+cfg.token).header("Accept","application/json");
   if(key!=null)req.header("X-Idempotency-Key",key);
   if(body==null)req.GET();else req.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
   var res=http.send(req.build(),HttpResponse.BodyHandlers.ofString());
   if(res.statusCode()<200||res.statusCode()>299)throw new Failure(res.statusCode());
   JsonNode n=json.readTree(res.body());if(!"success".equals(n.path("status").asText()))throw new IllegalStateException("Invalid SePay response");return n;
  }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException("SePay interrupted");}
   catch(java.io.IOException e){throw new IllegalStateException("SePay unavailable");}
 }
 public static String uuid(JsonNode n,String field){return UUID.fromString(n.path(field).asText()).toString();}
 public static String transactionId(JsonNode transaction) {
  String id = transaction.path("id").asText();
  if (!id.matches("[A-Za-z0-9_-]{1,36}")) {
   throw new IllegalStateException("Invalid SePay transaction ID");
  }
  return id;
 }
 public static long amount(JsonNode n,String field){try{return new java.math.BigDecimal(n.path(field).asText()).longValueExact();}catch(Exception e){throw new IllegalStateException("Invalid SePay amount");}}
}
