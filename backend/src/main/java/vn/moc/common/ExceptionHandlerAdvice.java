package vn.moc.common;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ExceptionHandlerAdvice {
  @ExceptionHandler({org.springframework.dao.TransientDataAccessException.class,
      org.springframework.dao.DataAccessResourceFailureException.class,
      org.springframework.transaction.CannotCreateTransactionException.class})
  ResponseEntity<?> unavailable() {
    return ResponseEntity.status(503).header("Retry-After", "5")
        .body(Map.of("message", "Hệ thống tạm gián đoạn. Vui lòng kiểm tra trạng thái trước khi thử lại."));
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<?> domain(ApiException e) {
    var response = ResponseEntity.status(e.status);
    if (e.status == org.springframework.http.HttpStatus.TOO_MANY_REQUESTS) response.header("Retry-After", "600");
    return response.body(Map.of("message", e.getMessage()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<?> invalid(MethodArgumentNotValidException e) {
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "message",
                e.getBindingResult().getFieldErrors().stream()
                    .map(x -> x.getField() + ": " + x.getDefaultMessage())
                    .findFirst()
                    .orElse("Dữ liệu không hợp lệ")));
  }

  @ExceptionHandler({DataIntegrityViolationException.class})
  ResponseEntity<?> conflict(Exception e) {
    return ResponseEntity.status(409)
        .body(Map.of("message", "Dữ liệu bị trùng hoặc thay đổi. Vui lòng tải lại."));
  }

  @ExceptionHandler({
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<?> malformed(Exception e) {
    return ResponseEntity.badRequest().body(Map.of("message", "Định dạng yêu cầu không hợp lệ"));
  }
}
