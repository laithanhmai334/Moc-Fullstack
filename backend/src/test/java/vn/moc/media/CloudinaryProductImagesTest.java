package vn.moc.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.moc.catalog.ProductDescription;
import vn.moc.common.ApiException;

class CloudinaryProductImagesTest {
  private static final String CONFIG = "cloudinary://1234:synthetic_secret@fixture";
  private static final String UPLOAD = "https://api.cloudinary.com/v1_1/fixture/image/upload";
  private static final String CDN = "https://res.cloudinary.com/fixture/image/upload/v123/";
  private static final Pattern PUBLIC_ID = Pattern.compile("moc/products/[0-9a-f-]{36}");
  @TempDir Path directory;

  @Test
  void storesReencodedUploadInCloudinaryAndKeepsEditorImage() throws Exception {
    var builder = RestClient.builder();
    var mock = MockRestServiceServer.bindTo(builder).build();
    var storage = new ProductImageStorage(directory.toString(), new CloudinaryProductImages(CONFIG, builder));
    mock.expect(requestTo(UPLOAD)).andExpect(method(HttpMethod.POST)).andRespond(request -> {
      var body = ((MockClientHttpRequest) request).getBodyAsString();
      var publicId = PUBLIC_ID.matcher(body);
      assertThat(publicId.find()).isTrue();
      String id = publicId.group();
      assertThat(body.contains("name=\"signature\"") && !body.contains("synthetic_secret")).isTrue();
      return withSuccess("""
          {"public_id":"%s","secure_url":"%s%s.png","format":"png"}
          """.formatted(id, CDN, id), MediaType.APPLICATION_JSON).createResponse(request);
    });

    String imageUrl = storage.save(png());
    mock.verify();
    assertThat(CloudinaryProductImages.isUploadedImageUrl(imageUrl)).isTrue();
    assertThat(directory).isEmptyDirectory();
    var descriptions = new ProductDescription();
    var image = "<p>Mô tả</p><img src='" + imageUrl + "'>";
    assertThat(descriptions.normalize(image, "html").text()).contains(imageUrl);
    assertThat(descriptions.normalize(image.replace("res.cloudinary.com", "res.cloudinary.com.example.org"), "html")
        .text()).doesNotContain("<img");
  }

  @Test
  void reportsCloudinaryFailureWithoutPublishingLocalUrl() throws Exception {
    var builder = RestClient.builder();
    var mock = MockRestServiceServer.bindTo(builder).build();
    var storage = new ProductImageStorage(directory.toString(), new CloudinaryProductImages(CONFIG, builder));
    mock.expect(requestTo(UPLOAD)).andRespond(withBadRequest());
    var file = png();
    assertThatThrownBy(() -> storage.save(file)).isInstanceOfSatisfying(ApiException.class,
        error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_GATEWAY));
    assertThat(directory).isEmptyDirectory();
    mock.verify();
  }

  private static MockMultipartFile png() throws Exception {
    var encoded = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(20, 30, BufferedImage.TYPE_INT_RGB), "PNG", encoded);
    return new MockMultipartFile("file", "sample.png", "image/png", encoded.toByteArray());
  }
}
