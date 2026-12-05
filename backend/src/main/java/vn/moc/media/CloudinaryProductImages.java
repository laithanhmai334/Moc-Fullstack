package vn.moc.media;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.moc.common.ApiException;

@Component
public class CloudinaryProductImages {
  private static final String DELIVERY = "https://res.cloudinary.com/";
  private static final String PREFIX = "moc/products/";
  private static final Pattern CONFIG = Pattern.compile("cloudinary://([0-9]+):([A-Za-z0-9_-]+)@([a-z0-9_-]+)");
  private static final Pattern DELIVERY_URL = Pattern.compile(
      Pattern.quote(DELIVERY) + "[a-z0-9_-]+/image/upload/v[0-9]+/" + PREFIX
          + "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.png");
  private final Credentials credentials;
  private final RestClient client;

  @Autowired
  public CloudinaryProductImages(@Value("${moc.cloudinary-url:}") String config) {
    this(config, httpClient());
  }

  CloudinaryProductImages(String config, RestClient.Builder client) {
    credentials = readCredentials(config);
    this.client = client.build();
  }

  boolean enabled() {
    return credentials != null;
  }

  public static boolean isUploadedImageUrl(String url) {
    return DELIVERY_URL.matcher(url).matches();
  }

  String upload(String id, byte[] png) {
    String publicId = PREFIX + id;
    String timestamp = Long.toString(Instant.now().getEpochSecond());
    var form = new LinkedMultiValueMap<String, Object>();
    form.add("file", new ByteArrayResource(png) {
      @Override public String getFilename() { return id + ".png"; }
    });
    form.add("api_key", credentials.key());
    form.add("overwrite", "false");
    form.add("public_id", publicId);
    form.add("timestamp", timestamp);
    form.add("signature", sha256("overwrite=false&public_id=" + publicId
        + "&timestamp=" + timestamp + credentials.secret()));

    try {
      var uploaded = client.post()
          .uri("https://api.cloudinary.com/v1_1/{cloud}/image/upload", credentials.cloud())
          .contentType(MediaType.MULTIPART_FORM_DATA)
          .body(form)
          .retrieve()
          .body(UploadResponse.class);
      if (uploaded != null && publicId.equals(uploaded.public_id()) && uploaded.secure_url() != null
          && isUploadedImageUrl(uploaded.secure_url())
          && uploaded.secure_url().startsWith(DELIVERY + credentials.cloud() + "/")
          && uploaded.secure_url().endsWith("/" + id + ".png")) {
        return uploaded.secure_url();
      }
    } catch (RestClientException ex) {
      throw unavailable();
    }
    throw unavailable();
  }

  private static Credentials readCredentials(String config) {
    if (config.isBlank()) return null;
    var matcher = CONFIG.matcher(config.trim());
    if (!matcher.matches()) throw new IllegalArgumentException("CLOUDINARY_URL không đúng định dạng");
    return new Credentials(matcher.group(1), matcher.group(2), matcher.group(3));
  }

  private static RestClient.Builder httpClient() {
    var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    var factory = new JdkClientHttpRequestFactory(http);
    factory.setReadTimeout(Duration.ofSeconds(25));
    return RestClient.builder().requestFactory(factory);
  }

  private static String sha256(String value) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private static ApiException unavailable() {
    return new ApiException(HttpStatus.BAD_GATEWAY, "Không tải được ảnh lên Cloudinary. Vui lòng thử lại.");
  }

  private record Credentials(String key, String secret, String cloud) {}
  private record UploadResponse(String public_id, String secure_url) {}
}
