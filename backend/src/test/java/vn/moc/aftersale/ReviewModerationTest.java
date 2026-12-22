package vn.moc.aftersale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ReviewModerationTest {
  private static final String ENDPOINT =
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent";
  private final ObjectMapper mapper = new ObjectMapper();
  private final RestClient.Builder client = RestClient.builder();
  private final MockRestServiceServer google = MockRestServiceServer.bindTo(client).build();

  @ParameterizedTest
  @CsvSource({"STOP,ALLOW,AUTO_APPROVED", "STOP,REVIEW,FLAGGED", "STOP,UNKNOWN,CHECK_UNAVAILABLE", "SAFETY,ALLOW,CHECK_UNAVAILABLE"})
  void requiresExplicitCompletedApproval(String finishReason, String decision, ReviewModeration.Decision expected) throws Exception {
    var part = Map.of("text", mapper.writeValueAsString(Map.of("decision", decision)));
    var response = Map.of("candidates", List.of(Map.of("finishReason", finishReason,
        "content", Map.of("parts", List.of(part)))));
    google.expect(requestTo(ENDPOINT))
        .andRespond(withSuccess(mapper.writeValueAsString(response), MediaType.APPLICATION_JSON));
    assertThat(moderation("synthetic-key").assess("Da mình bị rát sau khi dùng sản phẩm")).isEqualTo(expected);
    google.verify();
  }

  @Test
  void holdsReviewIfGoogleIsUnavailable() {
    google.expect(requestTo(ENDPOINT)).andRespond(withServiceUnavailable());
    assertThat(moderation("synthetic-key").assess("Giao hàng đúng hẹn")).isEqualTo(ReviewModeration.Decision.CHECK_UNAVAILABLE);
    google.verify();
  }

  @Test
  void holdsReviewWithoutSendingContactDetailsOrCallingWithoutKey() {
    assertThat(moderation("synthetic-key").assess("Liên hệ qua synthetic@example.test")).isEqualTo(ReviewModeration.Decision.FLAGGED);
    assertThat(moderation("synthetic-key").assess("Xem https://example.test")).isEqualTo(ReviewModeration.Decision.FLAGGED);
    assertThat(moderation("").assess("Giao hàng đúng hẹn")).isEqualTo(ReviewModeration.Decision.CHECK_UNAVAILABLE);
    google.verify();
  }

  private ReviewModeration moderation(String key) {
    return new ReviewModeration(mapper, key, "gemini-3.5-flash-lite", client.build());
  }
}
