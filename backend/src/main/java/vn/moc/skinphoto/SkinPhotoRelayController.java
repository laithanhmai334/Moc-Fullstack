package vn.moc.skinphoto;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Lets a hosted Next.js server reach the private photo quality service through this API. */
@RestController
public class SkinPhotoRelayController {
  static final int MAX_BYTES = 2 * 1024 * 1024;
  private static final Logger log = LoggerFactory.getLogger(SkinPhotoRelayController.class);

  private final HttpClient client = HttpClient.newBuilder()
      .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build();
  private final byte[] key;
  private final String service;

  public SkinPhotoRelayController(@Value("${moc.skin-photo.relay-key:}") String key,
      @Value("${moc.skin-photo.service-url:}") String service) {
    if (!key.isBlank() && key.trim().length() < 32)
      throw new IllegalStateException("SKIN_RELAY_KEY must contain at least 32 characters");
    this.key = key.trim().getBytes(StandardCharsets.UTF_8);
    this.service = service.trim();
  }

  @PostMapping("/api/internal/skin-photo/quality")
  ResponseEntity<String> quality(@RequestHeader(value="X-Moc-Relay-Key", defaultValue="") String supplied,
      HttpServletRequest request) throws IOException {
    if (key.length == 0 || service.isBlank()) return error(404, "not_found");
    if (!MessageDigest.isEqual(key, supplied.getBytes(StandardCharsets.UTF_8))) return error(401, "unauthorized");
    if (!MediaType.IMAGE_JPEG_VALUE.equals(request.getContentType())) return error(415, "invalid_photo");
    if (request.getContentLengthLong() > MAX_BYTES) return error(413, "photo_too_large");
    byte[] photo = request.getInputStream().readNBytes(MAX_BYTES + 1);
    if (photo.length > MAX_BYTES) return error(413, "photo_too_large");
    if (photo.length == 0) return error(400, "invalid_photo");
    try {
      var response = client.send(HttpRequest.newBuilder(URI.create(service).resolve("/quality"))
          .timeout(Duration.ofSeconds(10)).header("Content-Type", MediaType.IMAGE_JPEG_VALUE)
          .POST(HttpRequest.BodyPublishers.ofByteArray(photo)).build(), HttpResponse.BodyHandlers.ofString());
      return json(response.statusCode(), response.body());
    } catch (IOException failure) {
      log.warn("Skin photo service is unavailable ({})", failure.getClass().getSimpleName());
      return error(503, "photo_service_unavailable");
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return error(503, "photo_service_unavailable");
    }
  }

  private static ResponseEntity<String> error(int status, String code) {
    return json(status, "{\"error\":\"" + code + "\"}");
  }

  private static ResponseEntity<String> json(int status, String body) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
        .contentType(MediaType.APPLICATION_JSON).body(body);
  }
}
