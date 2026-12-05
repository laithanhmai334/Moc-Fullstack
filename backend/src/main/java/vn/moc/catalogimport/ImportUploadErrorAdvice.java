package vn.moc.catalogimport;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@RestControllerAdvice
public class ImportUploadErrorAdvice {
  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<?> tooLarge(MaxUploadSizeExceededException e) {
    return ResponseEntity.status(413)
        .body(Map.of("message", "Tệp vượt giới hạn tải lên."));
  }

  @ExceptionHandler(MissingServletRequestPartException.class)
  public ResponseEntity<?> missingFile(MissingServletRequestPartException e) {
    return ResponseEntity.badRequest()
        .body(Map.of("message", "Thiếu phần dữ liệu " + e.getRequestPartName()));
  }
}
