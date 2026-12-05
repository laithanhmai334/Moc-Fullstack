package vn.moc.delivery;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.common.ApiException;

@Component
public class DeliveryPhoto {
  private static final int MAX_BYTES = 5 * 1024 * 1024;

  public byte[] normalize(MultipartFile file) {
    if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
      throw ApiException.bad("Ảnh giao hàng phải có dung lượng từ 1 byte đến 5 MB");
    }
    try (var input = ImageIO.createImageInputStream(file.getInputStream())) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) throw ApiException.bad("Chỉ hỗ trợ ảnh JPEG hoặc PNG hợp lệ");
      var reader = readers.next();
      try {
        String format = reader.getFormatName();
        if (!format.equalsIgnoreCase("JPEG") && !format.equalsIgnoreCase("PNG")) {
          throw ApiException.bad("Chỉ hỗ trợ ảnh JPEG hoặc PNG");
        }
        reader.setInput(input, true, true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width < 1 || height < 1 || width > 6000 || height > 6000
            || (long) width * height > 20_000_000L) {
          throw ApiException.bad("Ảnh tối đa 6000 pixel mỗi chiều và 20 megapixel");
        }
        BufferedImage original = reader.read(0);
        double scale = Math.min(1.0, 1600.0 / Math.max(width, height));
        var image = new BufferedImage(Math.max(1, (int) (width * scale)),
            Math.max(1, (int) (height * scale)), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
          graphics.setColor(Color.WHITE);
          graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
          graphics.drawImage(original, 0, 0, image.getWidth(), image.getHeight(), null);
        } finally {
          graphics.dispose();
        }
        var output = new ByteArrayOutputStream();
        // Re-encoding removes EXIF/GPS and embedded source metadata.
        if (!ImageIO.write(image, "JPEG", output) || output.size() > MAX_BYTES) {
          throw ApiException.bad("Không thể xử lý ảnh giao hàng");
        }
        return output.toByteArray();
      } finally {
        reader.dispose();
      }
    } catch (IOException e) {
      throw ApiException.bad("Không đọc được ảnh. Vui lòng chọn ảnh JPEG hoặc PNG khác");
    }
  }
}
