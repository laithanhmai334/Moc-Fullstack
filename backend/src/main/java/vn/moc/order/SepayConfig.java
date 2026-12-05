package vn.moc.order;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
@Component
public class SepayConfig {
 private final boolean enabled;private final String merchant,secret,ipnSecret,returnUrl;
 public SepayConfig(@Value("${moc.sepay.enabled:false}") boolean enabled,
  @Value("${moc.sepay.merchant-id:}") String merchant,
  @Value("${moc.sepay.secret-key:}") String secret,
  @Value("${moc.sepay.ipn-secret:}") String ipnSecret,
  @Value("${moc.sepay.return-url:}") String returnUrl){
  this.enabled=enabled;this.merchant=merchant;this.secret=secret;this.ipnSecret=ipnSecret;this.returnUrl=returnUrl;
  if(enabled){
   if(merchant.isBlank()||secret.isBlank()||ipnSecret.isBlank())throw new IllegalArgumentException("Thiếu Merchant ID, Secret Key hoặc IPN Secret SePay Sandbox");
   URI u=URI.create(returnUrl);
   if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getQuery()!=null||u.getFragment()!=null)throw new IllegalArgumentException("SePay return-url cần HTTPS công khai, không có query/fragment");
  }
 }
 public boolean enabled(){return enabled;}
 public String merchant(){return merchant;}
 public String secret(){return secret;}
 public String returnUrl(){return returnUrl;}
 public boolean verifyIpn(String actual){return enabled&&actual!=null&&!actual.isBlank()&&actual.length()<=2048&&MessageDigest.isEqual(ipnSecret.getBytes(StandardCharsets.UTF_8),actual.getBytes(StandardCharsets.UTF_8));}
}
