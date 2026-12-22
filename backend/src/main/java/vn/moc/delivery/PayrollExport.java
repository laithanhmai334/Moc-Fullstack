package vn.moc.delivery;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.http.*;
import vn.moc.common.ApiException;

final class PayrollExport {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
      .withZone(PayrollCalculation.VIETNAM);
  private static final Map<String,String> TASK = Map.of("DELIVERY","Giao đơn","PICKUP","Lấy hàng đổi",
      "REPLACEMENT","Giao thay thế");

  static ResponseEntity<byte[]> download(List<ShipperPayrollView> rows, String month, String format,
      boolean individual) throws IOException {
    if (rows.isEmpty() || rows.get(0).revision()==0) throw ApiException.bad("Kỳ này chưa có bảng lương đã lưu");
    if (!format.equals("xlsx") && !format.equals("pdf")) throw ApiException.bad("Chọn Excel hoặc PDF");
    var data = new ArrayList<List<Object>>();
    data.add(List.of("MỘC  /  BẢNG LƯƠNG",month,"VND"));
    for (var row : rows) {
      var b = row.breakdown();
      var t = row.terms();
      data.add(List.of("#" + row.shipperId() + "  " + row.shipperName(),
          row.role().equals("SHIPPER") ? "Shipper" : "Nhân viên",
          row.disputed() ? "Khiếu nại" : row.receivedAt()!=null ? "Đã nhận" : row.paidAt()!=null ? "Đã trả" : "Chưa trả"));
      data.add(List.of("Công trong ca",b.days()+" ngày · "+b.regularMinutes()+" phút",b.timePay()));
      data.add(List.of("Đi trễ / vắng",b.lateMinutes()+" phút / "+b.absences()+" ca",""));
      data.add(List.of("Tăng ca",t.approvedMinutes()+" phút",b.overtimePay()));
      data.add(List.of("Giao, lấy và đổi hàng",row.deliveryCount()+" đơn gốc",b.taskPay()));
      data.add(List.of("Thưởng chất lượng",row.faultCount()+" lỗi · giảm "+row.reductionPercent()+"%",row.qualityBonus()));
      data.add(List.of("Thưởng KPI","",t.kpiBonus()));
      if ("EMPLOYEE".equals(row.role())) {
        data.add(List.of("Doanh số tính hoa hồng","",b.salesRevenue()));
        data.add(List.of("Hoa hồng",t.commissionPercent().toPlainString()+"%",b.commissionPay()));
      }
      data.add(List.of("Phụ cấp","",t.allowance()));
      data.add(List.of("Tổng lương",row.paidAt()==null ? "" : DATE.format(row.paidAt()),row.totalPay()));
      if (individual) {
        if (b.legacy()) data.add(List.of("Kỳ cũ chưa lưu chi tiết","",""));
        for (var task : b.tasks()) {
          data.add(List.of(TASK.get(task.kind())+" #"+task.orderId()+
              (task.exchangeId()==null ? "" : " · Đổi #"+task.exchangeId()),
              DATE.format(Instant.parse(task.completedAt())),task.amount()));
        }
        for (var shift : b.shifts())
          data.add(List.of(shift.date()+"   "+shift.starts()+" - "+shift.ends(),
              shift.regular()+" phút", "Trễ "+shift.late()+" phút"));
      }
    }
    if (!individual) data.add(List.of("Tổng kỳ",rows.size()+" người",
        rows.stream().mapToLong(ShipperPayrollView::totalPay).sum()));
    boolean pdf = format.equals("pdf");
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=luong-"+month+"."+format)
        .contentType(pdf ? MediaType.APPLICATION_PDF :
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
        .body(pdf ? pdf(data) : xlsx(data));
  }

  private static byte[] pdf(List<List<Object>> data) throws IOException {
    var out = new ByteArrayOutputStream();
    var numbers = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
    try (var doc = new PDDocument();
        var normal = PayrollExport.class.getResourceAsStream("/fonts/NotoSans-Regular.ttf");
        var bold = PayrollExport.class.getResourceAsStream("/fonts/NotoSans-Bold.ttf")) {
      var body = PDType0Font.load(doc,normal);
      var title = PDType0Font.load(doc,bold);
      int i = 1;
      while (i < data.size()) {
        var page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        try (var canvas = new PDPageContentStream(doc,page)) {
          int y = 793;
          line(canvas,title,data.get(0),y,numbers);
          y -= 32;
          while (i < data.size() && y > 45) {
            var row = data.get(i);
            String label = row.get(0).toString();
            if (label.startsWith("#") && y < 232) break;
            boolean strong = label.startsWith("#") || label.startsWith("Tổng");
            if (label.startsWith("#")) y -= 10;
            line(canvas,strong ? title : body,row,y,numbers);
            y -= 20;
            i++;
          }
        }
      }
      doc.save(out);
    }
    return out.toByteArray();
  }

  private static void line(PDPageContentStream canvas, PDType0Font font, List<Object> row, int y,
      NumberFormat numbers) throws IOException {
    canvas.setNonStrokingColor(0.12f,0.29f,0.20f);
    for (int col=0;col<3;col++) {
      var cell = row.get(col);
      String raw = cell instanceof Number ? numbers.format(cell) : cell.toString();
      StringBuilder value = new StringBuilder();
      float width = 0;
      for (int cp : raw.codePoints().toArray()) {
        String ch = Character.toString(cp);
        float w;
        try { w = font.getStringWidth(ch)/100; }
        catch (IllegalArgumentException unsupported) { ch = "?"; w = font.getStringWidth(ch)/100; }
        if (width+w > (col==0 ? 226 : col==1 ? 145 : 112)) { value.append("…"); break; }
        value.append(ch);
        width += w;
      }
      canvas.beginText();
      canvas.setFont(font,10);
      canvas.newLineAtOffset(col==0 ? 38 : col==1 ? 282 : 555-width,y);
      canvas.showText(value.toString());
      canvas.endText();
    }
  }

  // A single OOXML worksheet. Inline strings keep user-entered names literal, even when starting with '='.
  private static byte[] xlsx(List<List<Object>> data) throws IOException {
    var out = new ByteArrayOutputStream();
    try (var zip = new ZipOutputStream(out)) {
      entry(zip,"[Content_Types].xml","""
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
        <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
        <Default Extension="xml" ContentType="application/xml"/>
        <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
        <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
        </Types>""");
      entry(zip,"_rels/.rels",relationship("officeDocument","xl/workbook.xml"));
      entry(zip,"xl/_rels/workbook.xml.rels",relationship("worksheet","worksheets/sheet1.xml"));
      entry(zip,"xl/workbook.xml","""
        <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
        <sheets><sheet name="Bảng lương" sheetId="1" r:id="rId1"/></sheets></workbook>""");
      var xml = new StringBuilder("""
        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <cols><col min="1" max="1" width="48" customWidth="1"/><col min="2" max="3" width="30" customWidth="1"/></cols>
        <sheetData>""");
      for (var row : data) {
        xml.append("<row>");
        for (var cell : row) {
          if (cell instanceof Number) xml.append("<c><v>").append(cell).append("</v></c>");
          else xml.append("<c t=\"inlineStr\"><is><t>").append(cell.toString().replaceAll("\\p{Cntrl}"," ")
              .replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")).append("</t></is></c>");
        }
        xml.append("</row>");
      }
      entry(zip,"xl/worksheets/sheet1.xml",xml.append("</sheetData></worksheet>").toString());
    }
    return out.toByteArray();
  }

  private static String relationship(String type,String target) {
    return """
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/%s"
        Target="%s"/></Relationships>""".formatted(type,target);
  }

  private static void entry(ZipOutputStream zip, String name, String value) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(value.getBytes(StandardCharsets.UTF_8));
    zip.closeEntry();
  }
}
