package vn.moc.order;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
final class SepaySigner {
 static final List<String> KEYS=List.of("order_amount","merchant","currency","operation","order_description","order_invoice_number","customer_id","payment_method","success_url","error_url","cancel_url");
 static String raw(Map<String,String> fields){var parts=new ArrayList<String>();for(String k:KEYS)if(fields.containsKey(k))parts.add(k+"="+fields.get(k));return String.join(",",parts);}
 static String sign(String secret,Map<String,String> fields){try{var m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));return Base64.getEncoder().encodeToString(m.doFinal(raw(fields).getBytes(StandardCharsets.UTF_8)));}catch(java.security.GeneralSecurityException e){throw new IllegalStateException(e);}}
 private SepaySigner(){}
}
