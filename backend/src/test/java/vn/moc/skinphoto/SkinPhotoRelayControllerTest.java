package vn.moc.skinphoto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SkinPhotoRelayControllerTest {
  private static final String KEY = "synthetic-relay-key-0123456789abcdef";
  private static final byte[] PHOTO = {1, 2, 3};
  private final List<byte[]> received = new ArrayList<>();
  private HttpServer service;

  @BeforeEach
  void start() throws Exception {
    service = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    service.createContext("/quality", exchange -> {
      received.add(exchange.getRequestBody().readAllBytes());
      byte[] body = "{\"status\":\"ready\"}".getBytes();
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    service.start();
  }

  @AfterEach
  void stop() {
    service.stop(0);
  }

  @Test
  void relaysPhotoWithKey() throws Exception {
    mvc(KEY).perform(photo(PHOTO).header("X-Moc-Relay-Key", KEY)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.status").value("ready"));
    assertThat(received).containsExactly(PHOTO);
  }

  @Test
  void rejectsRequestsBeforeReachingService() throws Exception {
    mvc("").perform(photo(PHOTO).header("X-Moc-Relay-Key", "")).andExpect(status().isNotFound());
    mvc(KEY).perform(photo(PHOTO)).andExpect(status().isUnauthorized());
    mvc(KEY).perform(photo(PHOTO).header("X-Moc-Relay-Key", KEY + "x")).andExpect(status().isUnauthorized());
    mvc(KEY).perform(photo(PHOTO).contentType("image/png").header("X-Moc-Relay-Key", KEY))
        .andExpect(status().isUnsupportedMediaType());
    mvc(KEY).perform(photo(new byte[0]).header("X-Moc-Relay-Key", KEY)).andExpect(status().isBadRequest());
    mvc(KEY).perform(photo(new byte[SkinPhotoRelayController.MAX_BYTES + 1]).header("X-Moc-Relay-Key", KEY))
        .andExpect(status().isContentTooLarge());
    assertThat(received).isEmpty();
    assertThatThrownBy(() -> mvc("short")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void reportsStoppedService() throws Exception {
    var mvc = mvc(KEY);
    service.stop(0);
    mvc.perform(photo(PHOTO).header("X-Moc-Relay-Key", KEY)).andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.error").value("photo_service_unavailable"));
  }

  private MockHttpServletRequestBuilder photo(byte[] body) {
    return post("/api/internal/skin-photo/quality").contentType("image/jpeg").content(body);
  }

  private MockMvc mvc(String key) {
    return MockMvcBuilders.standaloneSetup(new SkinPhotoRelayController(key,
        "http://127.0.0.1:" + service.getAddress().getPort())).build();
  }
}
