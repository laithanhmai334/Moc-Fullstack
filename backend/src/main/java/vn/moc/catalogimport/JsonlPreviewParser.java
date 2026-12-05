package vn.moc.catalogimport;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.*;
import java.util.*;
import org.springframework.stereotype.Component;
import vn.moc.catalogimport.ImportModels.PreviewRow;
import vn.moc.common.ApiException;

@Component
public class JsonlPreviewParser {
  public static final int MAX_ROWS = 2000;
  public static final int MAX_BYTES = 10 * 1024 * 1024;
  private static final int MAX_LINE_CHARS = 100_000;
  private static final String SOURCE = "kaggle:kingabzpro/cosmetics-datasets";
  private final ObjectMapper mapper;

  public JsonlPreviewParser(ObjectMapper mapper) {
    this.mapper = mapper;
  }

  public List<PreviewRow> parse(byte[] bytes) {
    if (bytes.length == 0 || bytes.length > MAX_BYTES)
      throw ApiException.bad("File phải có dữ liệu và tối đa 10 MiB");
    List<PreviewRow> rows = new ArrayList<>();
    Set<String> keys = new HashSet<>();
    var decoder =
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
    try (var reader =
        new BufferedReader(new InputStreamReader(new ByteArrayInputStream(bytes), decoder))) {
      String text;
      int line = 0;
      while ((text = reader.readLine()) != null) {
        line++;
        if (line == 1 && text.startsWith("\uFEFF")) text = text.substring(1);
        if (text.isBlank()) continue;
        if (rows.size() >= MAX_ROWS) throw ApiException.bad("Tối đa 2.000 bản ghi mỗi lần nhập");
        var errors = new ArrayList<String>();
        var warnings = new ArrayList<String>();
        JsonNode payload = null;
        String name = "";
        if (text.length() > MAX_LINE_CHARS) {
          errors.add("Dòng vượt giới hạn 100.000 ký tự");
        } else {
          try {
            // FAIL_ON_TRAILING_TOKENS rejects two JSON objects on one line.
            JsonNode parsed =
                mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
            if (parsed == null || !parsed.isObject()) {
              errors.add("Mỗi dòng phải là một JSON object");
            } else {
              ObjectNode p = ((ObjectNode) parsed).deepCopy();
              payload = p;
              name = p.path("name").asText("");
              errors.addAll(new DraftPayloadValidator().errors(p));
              requiredText(p, "name", 150, errors);
              requiredText(p, "brand", 150, errors);
              if (!SOURCE.equals(p.path("source").asText()))
                errors.add("source không đúng bộ Cosmetics đã chuẩn hóa");
              String key = p.path("source_key").asText("");
              if (!key.matches("cosmetics:[0-9a-f]{64}"))
                errors.add("source_key không đúng định dạng");
              else if (!keys.add(key)) errors.add("source_key trùng trong file");
              if (!p.has("ingredients_raw") || !p.get("ingredients_raw").isTextual())
                errors.add("ingredients_raw phải là chuỗi");
              JsonNode flags = p.path("source_skin_flags");
              for (String flag : List.of("Combination", "Dry", "Normal", "Oily", "Sensitive")) {
                JsonNode value = flags.path(flag);
                if (!value.isIntegralNumber() || (value.intValue() != 0 && value.intValue() != 1))
                  errors.add("Cờ " + flag + " phải là số 0 hoặc 1");
              }
              JsonNode sourceWarnings = p.path("warnings");
              if (sourceWarnings.isArray())
                for (JsonNode warning : sourceWarnings) {
                  if (warnings.size() >= 30) break;
                  if (warning.isTextual())
                    warnings.add(
                        warning.asText().substring(0, Math.min(200, warning.asText().length())));
                }
              warnings.add(
                  "Dữ liệu nguồn chưa xác minh; giá, tồn kho và ảnh có thể là dữ liệu demo");
              // Never trust upload flags to activate a commercial product.
              p.put("active", false);
              p.put("review_status", "DRAFT");
            }
          } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            errors.add("JSON không hợp lệ hoặc dữ liệu bị cắt");
          }
        }
        rows.add(
            new PreviewRow(
                line, name, errors.isEmpty(), List.copyOf(errors), List.copyOf(warnings), payload));
      }
    } catch (IOException e) {
      throw ApiException.bad("File phải là UTF-8 hợp lệ");
    }
    if (rows.isEmpty()) throw ApiException.bad("File không có bản ghi JSONL");
    return List.copyOf(rows);
  }

  private void requiredText(JsonNode p, String field, int max, List<String> errors) {
    JsonNode value = p.path(field);
    if (!value.isTextual() || value.asText().isBlank() || value.asText().length() > max)
      errors.add(field + " phải có 1–" + max + " ký tự");
  }
}
