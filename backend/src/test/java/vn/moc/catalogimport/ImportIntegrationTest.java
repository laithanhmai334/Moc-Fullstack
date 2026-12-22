package vn.moc.catalogimport;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import vn.moc.catalogimport.ImportModels.*;
import vn.moc.common.ApiException;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ImportIntegrationTest {
  @Autowired ImportService service;
  @Autowired ImportRepository repository;
  @Autowired JsonlPreviewParser parser;
  @Autowired CsvPreviewParser csv;
  @Autowired DraftPublishService publisher;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  long adminId;

  @BeforeEach
  void setup() {
    db.update("DELETE FROM product_import_item");
    db.update("DELETE FROM catalog_import_batch");
    adminId =
        db.queryForObject("SELECT id FROM app_user WHERE email='admin@test.local'", Long.class);
  }

  String row(String key, String name) throws Exception {
    return preparedSample(mapper).get(0)
        .put("source_key", "cosmetics:" + key.repeat(64))
        .put("name", name)
        .toString();
  }

  static List<ObjectNode> preparedSample(ObjectMapper mapper) throws IOException {
    try (var stream = ImportIntegrationTest.class.getResourceAsStream("/import-sample50.jsonl")) {
      assertThat(stream).isNotNull();
      var lines = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
      var rows = new ArrayList<ObjectNode>();
      for (String line : lines) {
        var row = (ObjectNode) mapper.readTree(line);
        row.put("sku", "TEST-" + (rows.size() + 1));
        row.put("description", "Test catalog product");
        row.put("skins", "Normal");
        row.put("needs_text", "Daily care");
        row.put("ingredients", row.path("ingredients_raw").asText("Water"));
        row.put("bottle", "green");
        row.put("price_vnd", 100_000);
        row.put("stock", 20);
        row.put("category_id", 1);
        row.put("image_url", "/images/test.webp");
        rows.add(row);
      }
      return rows;
    }
  }

  static byte[] preparedSampleBytes(ObjectMapper mapper) throws IOException {
    return String.join("\n", preparedSample(mapper).stream().map(ObjectNode::toString).toList())
        .getBytes(StandardCharsets.UTF_8);
  }

  byte[] bytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void parsesUtf8BomAndShowsInvalidLines() throws Exception {
    var rows = parser.parse(bytes("\uFEFF" + row("a", "Test") + "\n{broken\n"));
    assertThat(rows).hasSize(2);
    assertThat(rows.get(0).valid()).isTrue();
    assertThat(rows.get(1).valid()).isFalse();
  }

  @Test
  void previewDoesNotCreateDraftsAndConfirmIsIdempotent() throws Exception {
    var preview = service.preview(adminId, bytes(row("a", "Test")));
    assertThat(repository.drafts(0, 20).total()).isZero();
    var receipt = service.confirm(adminId, preview.batchId(), false);
    assertThat(receipt.createdDrafts()).isEqualTo(1);
    assertThat(service.confirm(adminId, preview.batchId(), false)).isEqualTo(receipt);
    var draft = repository.drafts(0, 20).items().get(0);
    assertThat(draft.payload().path("active").asBoolean()).isFalse();
    assertThat(draft.payload().path("review_status").asText()).isEqualTo("DRAFT");
    assertThat(draft.productId()).isNull();
  }

  @Test
  void duplicateFilesDoNotOverwriteStoredDraft() throws Exception {
    var first = service.preview(adminId, bytes(row("a", "Original")));
    service.confirm(adminId, first.batchId(), false);
    var second = service.preview(adminId, bytes(row("a", "Changed")));
    var result = service.confirm(adminId, second.batchId(), false);
    assertThat(result.createdDrafts()).isZero();
    assertThat(result.skippedExisting()).isEqualTo(1);
    assertThat(repository.drafts(0, 20).items().get(0).payload().path("name").asText())
        .isEqualTo("Original");
  }

  @Test
  void invalidRowsPreventConfirmationEvenWithSkip() throws Exception {
    var preview = service.preview(adminId, bytes(row("a", "Test") + "\nnot-json"));
    assertThatThrownBy(() -> service.confirm(adminId, preview.batchId(), false))
        .isInstanceOf(ApiException.class);
    assertThat(repository.drafts(0, 20).total()).isZero();
    assertThatThrownBy(() -> service.confirm(adminId, preview.batchId(), true))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void duplicateWithinFileAndTrailingTokensAreRejected() throws Exception {
    var rows =
        parser.parse(
            bytes(row("a", "One") + "\n" + row("a", "Two") + "\n" + row("b", "Three") + " {}"));
    assertThat(rows.get(0).valid()).isTrue();
    assertThat(rows.get(1).valid()).isFalse();
    assertThat(rows.get(2).valid()).isFalse();
  }

  @Test
  void expiredAndOtherOwnersCannotConfirm() throws Exception {
    var preview = service.preview(adminId, bytes(row("a", "Test")));
    assertThatThrownBy(() -> service.confirm(adminId + 999, preview.batchId(), false))
        .isInstanceOf(ApiException.class);
    db.update(
        "UPDATE catalog_import_batch SET expires_at=CURRENT_TIMESTAMP - INTERVAL '2' DAY WHERE"
            + " id=?",
        preview.batchId());
    assertThatThrownBy(() -> service.confirm(adminId, preview.batchId(), false))
        .isInstanceOf(ApiException.class);
    assertThat(repository.drafts(0, 20).total()).isZero();
  }

  @Test
  void noValidRowsAndBadUtf8AreRejected() throws Exception {
    var preview = service.preview(adminId, bytes("not-json"));
    assertThatThrownBy(() -> service.confirm(adminId, preview.batchId(), true))
        .isInstanceOf(ApiException.class);
    assertThatThrownBy(() -> parser.parse(new byte[] {(byte) 0xC3, (byte) 0x28}))
        .isInstanceOf(ApiException.class);
  }

  @Test
  void authenticatedAdminCanUploadAndConfirmViaHttp() throws Exception {
    var csrfResult = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
    String token =
        mapper.readTree(csrfResult.getResponse().getContentAsString()).path("token").asText();
    Cookie csrf = new Cookie("XSRF-TOKEN", token);
    var login =
        mvc.perform(
                post("/api/auth/login")
                    .cookie(csrf)
                    .header("X-XSRF-TOKEN", token)
                    .contentType("application/json")
                    .content("{\"email\":\"admin@test.local\",\"password\":\"TestAdminOnly123!\"}"))
            .andExpect(status().isOk())
            .andReturn();
    Cookie auth =
        new Cookie(
            "MOC_AUTH",
            login.getResponse().getHeader("Set-Cookie").split(";", 2)[0].split("=", 2)[1]);
    var file =
        new MockMultipartFile(
            "file", "sample.jsonl", "application/octet-stream", bytes(row("a", "Test")));
    var result =
        mvc.perform(
                multipart("/api/admin/catalog-imports/preview")
                    .file(file)
                    .cookie(csrf, auth)
                    .header("X-XSRF-TOKEN", token))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.validRows").value(1))
            .andReturn();
    String id = mapper.readTree(result.getResponse().getContentAsString()).path("batchId").asText();
    mvc.perform(
            post("/api/admin/catalog-imports/batches/" + id + "/confirm")
                .cookie(csrf, auth)
                .header("X-XSRF-TOKEN", token)
                .contentType("application/json")
                .content("{\"skipInvalidRows\":false}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.createdDrafts").value(1));
    mvc.perform(get("/api/admin/catalog-imports/items").cookie(auth))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.total").value(1));
    mvc.perform(
            post("/api/admin/catalog-imports/batches/" + id + "/confirm")
                .cookie(auth)
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void anonymousCannotReadImports() throws Exception {
    mvc.perform(get("/api/admin/catalog-imports/items")).andExpect(status().isUnauthorized());
  }

  @Test
  @org.springframework.transaction.annotation.Transactional
  void csvPricesCanBeEditedBeforePublishing() throws Exception {
    byte[] file = bytes("""
        sku,name,category_id,description,cost_price_vnd,list_price_vnd,discount_percent,skins,ingredients,image_url
        SYNTHETIC-PRICING,Test CSV,1,Synthetic description,70000,100000,20,Da thường,Glycerin,/images/test.webp
        """);
    var preview = service.previewRows(adminId, file, csv.parse(file));
    assertThat(preview.validRows()).isEqualTo(1);
    service.confirm(adminId, preview.batchId(), false);
    long id = repository.drafts(0, 20).items().get(0).id();
    publisher.edit(id, mapper.readTree("""
        {"cost_price_vnd":75000,"list_price_vnd":120000,"discount_percent":25}
        """));
    long product = publisher.publish(id, false).productId();
    assertThat(db.queryForObject("SELECT cost_price FROM product WHERE id=?", Long.class, product)).isEqualTo(75000);
    assertThat(db.queryForObject("SELECT price FROM product WHERE id=?", Long.class, product)).isEqualTo(90000);
  }

  @Test
  void uploadedPreparedSampleHasFiftyValidRows() throws Exception {
    var preview = service.preview(adminId, preparedSampleBytes(mapper));
    assertThat(preview.totalRows()).isEqualTo(50);
    assertThat(preview.validRows()).isEqualTo(50);
    assertThat(service.confirm(adminId, preview.batchId(), false).createdDrafts()).isEqualTo(50);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @org.springframework.transaction.annotation.Transactional
  void csvCanCreateProductWithoutImage(boolean includeImageColumn) {
    String imageHeader = includeImageColumn ? ",image_url" : "";
    String imageCell = includeImageColumn ? "," : "";
    byte[] file = bytes(
        "sku,name,category_id,description,cost_price_vnd,list_price_vnd,skins,ingredients"
            + imageHeader + "\n"
            + "SYNTHETIC-NO-IMAGE,Test CSV,1,Synthetic description,70000,100000,Da thường,Glycerin"
            + imageCell + "\n");
    var preview = service.previewRows(adminId, file, csv.parse(file));
    assertThat(preview.validRows()).isEqualTo(1);
    service.confirm(adminId, preview.batchId(), false);
    long draftId = repository.drafts(0, 20).items().get(0).id();
    long productId = publisher.publish(draftId, false).productId();
    assertThat(db.queryForObject("SELECT image_url FROM product WHERE id=?", String.class, productId))
        .isNull();
  }
}
