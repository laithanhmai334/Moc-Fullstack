package vn.moc.order;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import vn.moc.auth.CurrentUser;
@RestController
public class SepayVaController {
 private final SepayVaStore store;private final OrderRepository orders;
 public SepayVaController(SepayVaStore store,OrderRepository orders){this.store=store;this.orders=orders;}
 @GetMapping("/api/orders/{id}/sepay-va")
 Map<String,Object> mine(@PathVariable long id,@AuthenticationPrincipal CurrentUser u){orders.get(id,u.id());return view(id);}
 @GetMapping("/api/admin/orders/{id}/sepay-va")
 Map<String,Object> admin(@PathVariable long id){orders.get(id,null);return view(id);}
 Map<String,Object> view(long id){
  if(store.db.queryForObject("SELECT COUNT(*) FROM sepay_va_order WHERE order_id=?",Integer.class,id)==0)return Map.of("available",false);
  var r=store.row(id);var result=new LinkedHashMap<String,Object>();result.put("available",true);
  for(String field:List.of("remote_id","qr_url","va_number","bank_name","account_name","amount","paid_amount","last_error"))result.put(field,r.get(field));
  result.put("orderStatus",store.db.queryForObject("SELECT status FROM shop_order WHERE id=?",String.class,id));
  return result;
 }
}
