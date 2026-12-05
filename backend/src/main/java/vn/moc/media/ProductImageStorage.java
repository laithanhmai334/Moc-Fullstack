package vn.moc.media;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import vn.moc.common.ApiException;
@Service
public class ProductImageStorage {
 public static final long MAX_BYTES=5L*1024*1024;
 private final Path root;
 private final CloudinaryProductImages cloudinary;
 public ProductImageStorage(@Value("${moc.product-image-dir:./uploads/product-images}") String directory,
     CloudinaryProductImages cloudinary) {
  root=Path.of(directory).toAbsolutePath().normalize();
  this.cloudinary=cloudinary;
 }
 public String save(MultipartFile file) throws IOException {
  if(file.isEmpty()||file.getSize()>MAX_BYTES)throw ApiException.bad("Ảnh phải có dữ liệu và tối đa 5 MiB");
  byte[] bytes;
  try(var in=file.getInputStream()) {bytes=in.readNBytes((int)MAX_BYTES+1);}
  if(bytes.length>MAX_BYTES)throw ApiException.bad("Ảnh tối đa 5 MiB");
  BufferedImage decoded;
  try(var stream=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
   var readers=ImageIO.getImageReaders(stream);
   if(!readers.hasNext())throw ApiException.bad("File không phải ảnh JPEG/PNG hợp lệ");
   var reader=readers.next();
   try {
    String format=reader.getFormatName();
    if(!format.equalsIgnoreCase("JPEG")&&!format.equalsIgnoreCase("PNG"))throw ApiException.bad("Chỉ nhận ảnh JPEG/PNG");
    reader.setInput(stream,true,true);
    int w=reader.getWidth(0),h=reader.getHeight(0);
    if(w<1||h<1||w>6000||h>6000||(long)w*h>16000000)throw ApiException.bad("Ảnh tối đa 6000px mỗi chiều và 16 triệu pixel");
    decoded=reader.read(0);
   } finally {reader.dispose();}
  } catch(javax.imageio.IIOException ex){throw ApiException.bad("Ảnh hỏng hoặc không đọc được");}
  if(decoded==null)throw ApiException.bad("Không đọc được ảnh");
  double scale=Math.min(1,1200.0/Math.max(decoded.getWidth(),decoded.getHeight()));
  var output=new BufferedImage(Math.max(1,(int)(decoded.getWidth()*scale)),Math.max(1,(int)(decoded.getHeight()*scale)),BufferedImage.TYPE_INT_RGB);
  var g=output.createGraphics();
  try {g.setColor(Color.WHITE);g.fillRect(0,0,output.getWidth(),output.getHeight());g.drawImage(decoded,0,0,output.getWidth(),output.getHeight(),null);} finally {g.dispose();}
  String id=UUID.randomUUID().toString();
  if(cloudinary.enabled()) {
   try(var encoded=new ByteArrayOutputStream()) {
    writePng(output,encoded);
    return cloudinary.upload(id,encoded.toByteArray());
   }
  }
  Files.createDirectories(root);
  String name=id+".png";Path path=root.resolve(name);
  try(var out=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW)) {
   writePng(output,out);
  }catch(IOException ex){Files.deleteIfExists(path);throw ex;}
  return "/api/product-images/"+name;
 }
 private static void writePng(BufferedImage image, OutputStream target) throws IOException {
  if(!ImageIO.write(image,"PNG",target))throw new IOException("Không mã hóa được ảnh");
 }
 public Path get(String name){
  if(!name.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.png"))throw ApiException.missing();
  Path path=root.resolve(name).normalize();
  if(!path.startsWith(root)||!Files.isRegularFile(path))throw ApiException.missing();return path;
 }
}
