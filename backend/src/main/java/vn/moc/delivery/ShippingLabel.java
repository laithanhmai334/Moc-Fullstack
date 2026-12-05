package vn.moc.delivery;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.qrcode.QRCodeWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.moc.order.OrderView;
import vn.moc.order.OrderContact;

@Component
public class ShippingLabel {
  private static final float WIDTH = PDRectangle.A5.getWidth();
  private static final float MIN_HEIGHT = PDRectangle.A5.getHeight();
  private static final float MARGIN = 18;
  private static final float CARD_WIDTH = WIDTH - 2 * MARGIN;
  private static final float GAP = 10;
  private static final float HALF_WIDTH = (CARD_WIDTH - GAP) / 2;
  private static final float BODY_SIZE = 8.5f;
  private static final float LINE_HEIGHT = 11.5f;
  private static final Color LINE = new Color(105, 105, 105);
  private static final DateTimeFormatter ORDER_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
      .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
  private static final String MOCK_WAREHOUSE = "Địa chỉ giả lập: Kho Mộc, Khu mẫu, TP. Hồ Chí Minh";
  private static final String COMMITMENT =
      "Người gửi phải cam kết hàng có đủ giấy tờ hợp lệ, đúng nội dung khai báo và được đóng gói an toàn.";

  public enum Direction {
    RETURN("TR", "GỬI HÀNG TRẢ", "REVERSE"),
    REPLACEMENT("TH", "GỬI HÀNG THAY THẾ", "THAY THẾ"),
    OUTBOUND("GH", "GIAO HÀNG", "GIAO ĐI");

    private final String prefix;
    private final String title;
    private final String tag;

    Direction(String prefix, String title, String tag) {
      this.prefix = prefix;
      this.title = title;
      this.tag = tag;
    }

    public String code(long referenceId) {
      return "MV-" + prefix + "-" + referenceId;
    }
  }

  public record ParcelItem(String name, int quantity) {}
  private record Contact(String name, String phone, String address) {}

  private final Contact warehouse;

  public ShippingLabel(
      @Value("${moc.exchange.warehouse-address:}") String warehouseAddress,
      @Value("${moc.exchange.warehouse-phone:}") String warehousePhone) {
    warehouse = new Contact("Kho Mộc", warehousePhone.strip(),
        warehouseAddress.isBlank() ? MOCK_WAREHOUSE : warehouseAddress.strip());
  }

  public byte[] render(OrderView order, Direction direction, long referenceId, List<ParcelItem> items, OrderContact contact) {
    var customer = contact == null ? new Contact(order.recipient(), order.phone(), order.address())
        : new Contact(contact.recipient(), contact.phone(), contact.address());
    var sender = direction == Direction.RETURN ? customer : warehouse;
    var receiver = direction == Direction.RETURN ? warehouse : customer;
    String code = direction.code(referenceId);

    try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
      var regular = loadFont(document, "Regular");
      var bold = loadFont(document, "Bold");
      var senderLines = contactLines(sender, regular);
      var receiverLines = contactLines(receiver, regular);
      var contents = new ArrayList<String>();
      for (var item : items) wrap(contents, item.quantity() + " × " + item.name(), regular, CARD_WIDTH - 20);
      var commitment = new ArrayList<String>();
      wrap(commitment, COMMITMENT, regular, CARD_WIDTH - 20);

      float contactsHeight = sectionHeight(Math.max(senderLines.size(), receiverLines.size()));
      float goodsHeight = sectionHeight(contents.size());
      float commitmentHeight = sectionHeight(commitment.size());
      float height = Math.max(MIN_HEIGHT, 222 + contactsHeight + goodsHeight
          + 47 + 65 + commitmentHeight + 4 * GAP + MARGIN);
      document.getDocumentInformation().setTitle("Mộc Shipping - " + code);
      var page = new PDPage(new PDRectangle(WIDTH, height));
      document.addPage(page);
      try (var canvas = new PDPageContentStream(document, page)) {
        header(canvas, regular, bold, height, direction.tag);
        tracking(canvas, regular, bold, height, order, direction, referenceId, code);
        float top = height - 222;
        section(canvas, regular, bold, "ĐẾN / NGƯỜI NHẬN", receiverLines,
            MARGIN + HALF_WIDTH + GAP, top, HALF_WIDTH, contactsHeight);
        section(canvas, regular, bold, "TỪ / NGƯỜI GỬI", senderLines,
            MARGIN, top, HALF_WIDTH, contactsHeight);
        top -= contactsHeight + GAP;
        section(canvas, regular, bold, "NỘI DUNG HÀNG", contents,
            MARGIN, top, CARD_WIDTH, goodsHeight);
        top -= goodsHeight + GAP;
        parcelTerms(canvas, regular, bold, top, amountToCollect(order, direction));
        top -= 47 + GAP;
        handover(canvas, regular, bold, top);
        top -= 65 + GAP;
        section(canvas, regular, bold, "CAM KẾT NGƯỜI GỬI", commitment,
            MARGIN, top, CARD_WIDTH, commitmentHeight);
      }
      document.save(output);
      return output.toByteArray();
    } catch (IOException error) {
      throw new UncheckedIOException("Không thể tạo nhãn vận đơn PDF", error);
    } catch (WriterException error) {
      throw new IllegalStateException("Không thể tạo mã QR vận đơn", error);
    }
  }

  private static long amountToCollect(OrderView order, Direction direction) {
    var payment = order.payment();
    return direction == Direction.OUTBOUND && payment != null
        && "COD".equals(payment.method()) && !"PAID".equals(payment.status()) ? order.total() : 0L;
  }

  private static PDType0Font loadFont(PDDocument document, String weight) throws IOException {
    try (var input = ShippingLabel.class.getResourceAsStream("/fonts/NotoSans-" + weight + ".ttf")) {
      return PDType0Font.load(document, Objects.requireNonNull(input, "Missing Noto Sans font"));
    }
  }

  private static void header(PDPageContentStream canvas, PDType0Font regular, PDType0Font bold,
      float height, String tag) throws IOException {
    float bottom = height - 74;
    frame(canvas, MARGIN, height - 18, CARD_WIDTH, 56);
    canvas.setStrokingColor(Color.BLACK);
    canvas.setLineWidth(1.4f);
    canvas.addRect(30, bottom + 17, 26, 23);
    canvas.moveTo(30, bottom + 31);
    canvas.lineTo(56, bottom + 31);
    canvas.moveTo(43, bottom + 31);
    canvas.lineTo(43, bottom + 40);
    canvas.moveTo(36, bottom + 23);
    canvas.lineTo(45, bottom + 23);
    canvas.stroke();
    text(canvas, bold, 21, 68, bottom + 28, "Mộc Shipping");
    text(canvas, regular, 9, 69, bottom + 13, "Đơn vị vận chuyển giả lập");
    float tagWidth = bold.getStringWidth(tag) * 9 / 1000 + 18;
    float tagX = WIDTH - MARGIN - tagWidth - 12;
    frame(canvas, tagX, bottom + 38, tagWidth, 19);
    text(canvas, bold, 9, tagX + 9, bottom + 25, tag);
  }

  private static void tracking(PDPageContentStream canvas, PDType0Font regular, PDType0Font bold, float height,
      OrderView order, Direction direction, long referenceId, String code) throws IOException, WriterException {
    text(canvas, bold, 12, MARGIN, height - 96, direction.title);
    text(canvas, regular, 8, MARGIN, height - 110, "Mã vận đơn");
    text(canvas, bold, 17, MARGIN, height - 130, code);
    barcode(canvas, code, height - 169, CARD_WIDTH - 96);
    float qrX = WIDTH - MARGIN - 82;
    qr(canvas, code, qrX, height - 174, 82);
    text(canvas, regular, 8, qrX + 26, height - 184, "Mã QR");
    String reference = "Mã đơn hàng: #" + order.id()
        + (direction == Direction.OUTBOUND ? "" : "  /  Yêu cầu #" + referenceId);
    text(canvas, bold, 9, MARGIN, height - 196, reference);
    text(canvas, regular, 9, MARGIN, height - 210, "Ngày đặt hàng: " + ORDER_DATE.format(order.createdAt()));
  }

  private static void parcelTerms(PDPageContentStream canvas, PDType0Font regular, PDType0Font bold,
      float top, long amount) throws IOException {
    frame(canvas, MARGIN, top, HALF_WIDTH, 47);
    text(canvas, regular, 9, MARGIN + 9, top - 16, "Tiền thu người nhận");
    String money = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(amount) + " ₫";
    text(canvas, bold, 14, MARGIN + 9, top - 36, money);
    float right = MARGIN + HALF_WIDTH + GAP;
    frame(canvas, right, top, HALF_WIDTH, 47);
    text(canvas, regular, 9, right + 9, top - 16, "Khối lượng tối đa");
    text(canvas, bold, 14, right + 9, top - 36, "5 kg");
  }

  private static void handover(PDPageContentStream canvas, PDType0Font regular, PDType0Font bold,
      float top) throws IOException {
    section(canvas, regular, bold, "CHỈ DẪN GIAO HÀNG",
        List.of("Chuyển hoàn sau 3 lần phát.", "Lưu kho tối đa 5 ngày."),
        MARGIN, top, HALF_WIDTH, 65);
    float right = MARGIN + HALF_WIDTH + GAP;
    frame(canvas, right, top, HALF_WIDTH, 65);
    text(canvas, bold, 8.5f, right + 9, top - 15, "CHỮ KÝ NGƯỜI NHẬN");
    canvas.setStrokingColor(LINE);
    canvas.moveTo(right + 9, top - 51);
    canvas.lineTo(right + HALF_WIDTH - 9, top - 51);
    canvas.stroke();
  }

  private static List<String> contactLines(Contact contact, PDType0Font font) throws IOException {
    var lines = new ArrayList<String>();
    wrap(lines, contact.name(), font, HALF_WIDTH - 20);
    if (!contact.phone().isBlank()) wrap(lines, contact.phone(), font, HALF_WIDTH - 20);
    wrap(lines, contact.address(), font, HALF_WIDTH - 20);
    return lines;
  }

  private static void wrap(List<String> lines, String input, PDType0Font font, float maxWidth) throws IOException {
    String normalized = Normalizer.normalize(input, Normalizer.Form.NFC).replaceAll("[\\p{Z}\\s]+", " ").strip();
    var printable = new StringBuilder();
    for (int start = 0; start < normalized.length();) {
      int end = start + Character.charCount(normalized.codePointAt(start));
      String character = normalized.substring(start, end);
      try {
        font.getStringWidth(character);
        printable.append(character);
      } catch (IllegalArgumentException unsupportedGlyph) {
        printable.append('?');
      }
      start = end;
    }

    String remaining = printable.toString();
    while (!remaining.isEmpty()) {
      int end = 0;
      int space = -1;
      float width = 0;
      while (end < remaining.length()) {
        int next = end + Character.charCount(remaining.codePointAt(end));
        width += font.getStringWidth(remaining.substring(end, next)) * BODY_SIZE / 1000;
        if (width > maxWidth) break;
        if (remaining.charAt(end) == ' ') space = end;
        end = next;
      }
      if (end < remaining.length() && space > 0) end = space;
      lines.add(remaining.substring(0, end));
      remaining = remaining.substring(end).stripLeading();
    }
  }

  private static float sectionHeight(int lines) {
    return 26 + LINE_HEIGHT * lines;
  }

  private static void section(PDPageContentStream canvas, PDType0Font regular, PDType0Font bold,
      String title, List<String> lines, float x, float top, float width, float height) throws IOException {
    frame(canvas, x, top, width, height);
    text(canvas, bold, 8.5f, x + 9, top - 15, title);
    float y = top - 28;
    for (String line : lines) {
      text(canvas, regular, BODY_SIZE, x + 9, y, line);
      y -= LINE_HEIGHT;
    }
  }

  private static void frame(PDPageContentStream canvas, float x, float top, float width, float height)
      throws IOException {
    canvas.setStrokingColor(LINE);
    canvas.setLineWidth(.6f);
    canvas.addRect(x, top - height, width, height);
    canvas.stroke();
  }

  private static void barcode(PDPageContentStream canvas, String code, float y, float width) throws IOException {
    boolean[] pattern = new Code128Writer().encode(code);
    float module = width / (pattern.length + 20);
    canvas.setNonStrokingColor(Color.BLACK);
    for (int start = 0; start < pattern.length;) {
      if (!pattern[start]) {
        start++;
        continue;
      }
      int end = start + 1;
      while (end < pattern.length && pattern[end]) end++;
      canvas.addRect(MARGIN + (start + 10) * module, y, (end - start) * module, 29);
      start = end;
    }
    canvas.fill();
  }

  private static void qr(PDPageContentStream canvas, String code, float x, float y, float size)
      throws IOException, WriterException {
    var matrix = new QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 1, 1);
    float module = size / matrix.getWidth();
    canvas.setNonStrokingColor(Color.BLACK);
    for (int row = 0; row < matrix.getHeight(); row++) {
      for (int col = 0; col < matrix.getWidth(); col++) {
        if (matrix.get(col, row))
          canvas.addRect(x + col * module, y + (matrix.getHeight() - row - 1) * module, module, module);
      }
    }
    canvas.fill();
  }

  private static void text(PDPageContentStream canvas, PDType0Font font, float size, float x, float y,
      String value) throws IOException {
    canvas.setNonStrokingColor(Color.BLACK);
    canvas.beginText();
    canvas.setFont(font, size);
    canvas.newLineAtOffset(x, y);
    canvas.showText(value);
    canvas.endText();
  }
}
