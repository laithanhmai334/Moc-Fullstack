package vn.moc.order;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.moc.auth.CurrentUser;
@RestController
public class SepayController {
 private final SepayService service;private final SepayConfig config;private final ObjectMapper strict;
 public SepayController(SepayService service,SepayConfig config,ObjectMapper mapper){this.service=service;this.config=config;this.strict=mapper.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);}
 @PostMapping("/api/orders/{id}/sepay")
 SepayService.Checkout create(@AuthenticationPrincipal CurrentUser user,@PathVariable long id){return service.create(id,user.id());}
 @GetMapping("/api/payments/sepay/attempts/{ref}")
 SepayService.Status status(@AuthenticationPrincipal CurrentUser user,@PathVariable String ref){return service.status(ref,user.id());}
 @PostMapping(value="/api/payments/sepay/ipn",consumes=MediaType.APPLICATION_JSON_VALUE)
 ResponseEntity<?> ipn(@RequestHeader(value="X-Secret-Key",required=false) String secret,@RequestBody String raw){
  if(!config.verifyIpn(secret))return ResponseEntity.status(401).build();
  if(raw.length()>20000)return ResponseEntity.badRequest().build();
  try{var body=strict.readTree(raw);if(body==null||!body.isObject())return ResponseEntity.badRequest().build();service.ipn(body);return ResponseEntity.ok(java.util.Map.of("success",true));}
  catch(vn.moc.common.ApiException|com.fasterxml.jackson.core.JsonProcessingException e){return ResponseEntity.badRequest().build();}
  catch(RuntimeException e){return ResponseEntity.status(500).build();}
 }
}
