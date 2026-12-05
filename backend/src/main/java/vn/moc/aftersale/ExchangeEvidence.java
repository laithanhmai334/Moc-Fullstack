package vn.moc.aftersale;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.common.ApiException;

public record ExchangeEvidence(String mediaType, byte[] content) {
  private static final long MB = 1024L * 1024;

  static List<ExchangeEvidence> read(List<MultipartFile> files) {
    if (files == null) return List.of();
    if (files.size() > 4) throw ApiException.bad("Tối đa 3 ảnh và 1 video");
    int images = 0;
    int videos = 0;
    var evidence = new ArrayList<ExchangeEvidence>();
    for (MultipartFile file : files) {
      if (file.isEmpty() || file.getSize() > 20 * MB) {
        throw ApiException.bad("Tệp minh chứng rỗng hoặc vượt quá 20 MB");
      }
      try {
        byte[] bytes = file.getBytes();
        String type = detect(bytes);
        if (type.startsWith("image/")) {
          if (++images > 3 || bytes.length > 3 * MB) {
            throw ApiException.bad("Tối đa 3 ảnh, mỗi ảnh tối đa 3 MB");
          }
        } else if (++videos > 1) {
          throw ApiException.bad("Tối đa 1 video");
        }
        evidence.add(new ExchangeEvidence(type, bytes));
      } catch (IOException e) {
        throw ApiException.bad("Không đọc được tệp minh chứng");
      }
    }
    return evidence;
  }

  private static String detect(byte[] bytes) {
    if (startsAt(bytes, 0, 255, 216, 255)) return "image/jpeg";
    if (startsAt(bytes, 0, 137, 80, 78, 71, 13, 10, 26, 10)) return "image/png";
    if (startsAt(bytes, 4, 'f', 't', 'y', 'p') && bytes.length >= 16) return "video/mp4";
    if (startsAt(bytes, 0, 26, 69, 223, 163)) return "video/webm";
    throw ApiException.bad("Chỉ hỗ trợ ảnh JPG, PNG và video MP4, WebM");
  }

  private static boolean startsAt(byte[] bytes, int offset, int... signature) {
    if (bytes.length < offset + signature.length) return false;
    for (int i = 0; i < signature.length; i++) {
      if (Byte.toUnsignedInt(bytes[offset + i]) != signature[i]) return false;
    }
    return true;
  }

  String extension() {
    return switch (mediaType) {
      case "image/jpeg" -> ".jpg";
      case "image/png" -> ".png";
      case "video/webm" -> ".webm";
      default -> ".mp4";
    };
  }
}
