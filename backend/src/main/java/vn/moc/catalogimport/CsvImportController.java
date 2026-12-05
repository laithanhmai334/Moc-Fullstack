package vn.moc.catalogimport;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.auth.CurrentUser;
import vn.moc.common.ApiException;
@RestController
public class CsvImportController {
 private final CsvPreviewParser parser;private final ImportService service;
 public CsvImportController(CsvPreviewParser parser,ImportService service){this.parser=parser;this.service=service;}
 @PostMapping(value="/api/admin/catalog-imports/preview-csv",consumes="multipart/form-data")
 @ResponseStatus(HttpStatus.CREATED)
 public ImportModels.Preview preview(@AuthenticationPrincipal CurrentUser user,@RequestParam("file") MultipartFile file)throws IOException{
  if(user==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"Vui lòng đăng nhập");
  if(!"ADMIN".equals(user.role()))throw new ApiException(HttpStatus.FORBIDDEN,"Chỉ admin được nhập sản phẩm");
  if(file.isEmpty()||file.getSize()>JsonlPreviewParser.MAX_BYTES)throw ApiException.bad("File phải có dữ liệu và tối đa 10 MiB");
  byte[] bytes=file.getBytes();return service.previewRows(user.id(),bytes,parser.parse(bytes));
 }
}
