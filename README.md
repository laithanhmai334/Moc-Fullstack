# Mộc — Spring Boot + Next.js + PostgreSQL

Mã nguồn full-stack cho phần lõi website chăm sóc da, giữ giao diện kem–olive của bản Mộc.
Đây là dự án học tập có lưu dữ liệu thật; danh mục và thuộc tính sản phẩm vẫn là dữ liệu minh họa.

## Có gì hoạt động
- Đăng ký, đăng nhập, đăng xuất với BCrypt, JWT trong cookie HttpOnly, CSRF và phân quyền CUSTOMER/ADMIN/SHIPPER.
- Danh sách, tìm kiếm, lọc 4 danh mục, phân trang, chi tiết sản phẩm từ API.
- Lưu hồ sơ da và gợi ý rule-based có giải thích, loại trừ thành phần khai báo.
- Giỏ hàng trên trình duyệt; đặt đơn COD vào database, kiểm tra tồn kho, snapshot giá.
- Khách xem đơn, yêu cầu đổi từng sản phẩm và đánh giá sản phẩm đã mua sau khi đơn được giao.
- Admin quản lý đơn, sản phẩm, phiếu nhập theo nhà cung cấp, danh mục, loại da, khách hàng, đánh giá và báo cáo.
- Flyway schema/seed; Docker Compose và integration tests.

## Chạy nhanh bằng Docker Desktop (Windows)
1. Cài Docker Desktop, bật Linux containers/WSL2.
2. Giải nén, mở PowerShell trong thư mục có `compose.yaml`.
3. `Copy-Item .env.example .env`
4. Sửa `.env`: đặt DATABASE_PASSWORD, ADMIN_EMAIL, ADMIN_PASSWORD riêng. Mật khẩu admin 12–72 ký tự. Không commit .env.
5. `docker compose up --build`
6. Chờ backend và frontend khởi động, mở http://localhost:3000.
7. Đăng nhập bằng ADMIN_EMAIL/ADMIN_PASSWORD → Quản trị. Hoặc đăng ký tài khoản khách hàng.

Dừng: `docker compose down`. Dữ liệu vẫn còn trong Docker volume.
Không dùng `docker compose down -v` nếu cần giữ dữ liệu, vì lệnh đó xóa volume database.
Port 5432 đã dùng? Đổi mapping bên trái thành `127.0.0.1:5433:5432`; kết nối nội bộ Compose không đổi.
Không đổi localhost thành 127.0.0.1 giữa phiên vì cookie khác host.

## Chạy để phát triển (IntelliJ / VS Code)
Yêu cầu: JDK 17+, Maven 3.9+, Node.js 22 LTS, PostgreSQL 16 (hoặc Docker).

### Database
Sau khi tạo .env ở gốc: `docker compose up -d database`.

### Backend — PowerShell
Mở terminal trong `backend`:
```powershell
$env:DATABASE_URL="jdbc:postgresql://localhost:5432/moc"
$env:DATABASE_USER="moc"
$env:DATABASE_PASSWORD="mat-khau-trung-voi-env"
$env:ADMIN_EMAIL="admin@moc.local"
$env:ADMIN_PASSWORD="mat-khau-admin-rieng-tu-12-ky-tu"
mvn spring-boot:run
```
Hoặc đặt các environment variables này trong Run Configuration của IntelliJ, chạy MocApplication.
Spring Boot không tự đọc file .env ở gốc; Compose đọc nó, còn chạy IDE phải đặt biến môi trường.
Admin được tạo khi email chưa tồn tại. Thay ADMIN_PASSWORD sau đó không tự reset tài khoản cũ.

Backend tự tạo khóa ký JWT mới mỗi lần khởi động khi chạy ngoài production và chưa đặt `AUTH_JWT_SECRET`. Đặt biến này thành khóa Base64 cố định để giữ phiên đăng nhập sau khi khởi động lại.

### Khôi phục mật khẩu khách hàng

Đặt `PASSWORD_RESET_ORIGIN` là origin HTTPS của cửa hàng và `PASSWORD_RESET_FROM` là địa chỉ gửi đã được xác thực tại nhà cung cấp email. Cấu hình `SMTP_HOST`, `SMTP_PORT` (mặc định `587`), `SMTP_USERNAME` và `SMTP_PASSWORD` cho máy chủ SMTP hỗ trợ STARTTLS. Dùng các biến ở backend hoặc file môi trường của Compose. Dùng hộp thư kiểm thử để xác nhận thư đến và liên kết mở đúng origin trước khi bật cho khách hàng.

### Thử xác thực trên Windows local

Đặt khóa riêng của từng Admin trong `backend/.env.local` theo định dạng `ADMIN_TOTP_SECRETS` ở phần production và bật `moc.auth.admin-mfa-required=true`. Nhập phần giá trị Base32 của đúng email vào ứng dụng xác thực theo thời gian. Khi đăng nhập, nhập mã 6 số đang hiển thị. Mỗi mã chỉ dùng được một lần.

Để nhận thư thử, cài Mailpit tại `%LOCALAPPDATA%\Moc\Mailpit\mailpit.exe`. Thêm các dòng sau vào `backend/.env.local` rồi chạy `backend/start-local.ps1`. Cấu hình SMTP này chỉ dùng cho Mailpit trên máy cá nhân.

```properties
MOC_LOCAL_MAILPIT=true
SMTP_HOST=127.0.0.1
SMTP_PORT=1025
spring.mail.properties.mail.smtp.auth=false
spring.mail.properties.mail.smtp.starttls.enable=false
spring.mail.properties.mail.smtp.starttls.required=false
PASSWORD_RESET_ORIGIN=http://localhost:3000
PASSWORD_RESET_FROM=no-reply@moc.local
```

Dùng tài khoản khách hàng thử tại [Quên mật khẩu](http://localhost:3000/reset-password) và mở thư trong [Mailpit](http://127.0.0.1:8025). Liên kết dùng một lần trong 30 phút. Hai yêu cầu gửi thư cách nhau ít nhất 5 phút. Đổi thành công sẽ đăng xuất mọi phiên cũ của khách hàng. Mọi người dùng trên cùng máy có thể đọc hộp thư thử. Không công khai cổng 8025 hoặc 1025 qua tunnel.

### Swagger UI

Khi backend chạy, mở [Swagger UI](http://localhost:8080/swagger-ui.html) để xem và thử các endpoint Spring Boot. Có thể tải đặc tả [OpenAPI JSON](http://localhost:8080/v3/api-docs) hoặc [YAML](http://localhost:8080/v3/api-docs.yaml). Swagger UI và đặc tả OpenAPI mặc định tắt với profile `production`.

Để thử luồng đăng nhập hoặc gọi API ghi dữ liệu, xem [hướng dẫn xác thực trong Swagger UI](docs/API.md#swagger-ui).

### Frontend
Mở terminal khác trong `frontend`:
```powershell
Copy-Item .env.example .env.local
npm ci
npm run dev
```

Khi chạy bằng `npm run dev`, trang chi tiết chưa có đánh giá công khai sẽ hiển thị mục **Đánh giá minh họa** với ba nhận xét mẫu theo danh mục. Bản build production chỉ hiển thị đánh giá thật.
Mở http://localhost:3000. Chỉnh source trong `src/`.

### Lưu ảnh sản phẩm trên Cloudinary

Đặt `CLOUDINARY_URL` ở backend để ảnh chính, ảnh phụ và ảnh trong mô tả tải từ trang quản trị được lưu trên Cloudinary. Với Compose, đặt biến này trong `.env` ở gốc. Khi chạy Spring Boot trực tiếp, đặt biến trong môi trường của backend. Luồng tải ảnh vẫn qua endpoint quản trị của Mộc. `PRODUCT_IMAGE_DIR` tiếp tục phục vụ các đường dẫn ảnh cũ và là nơi lưu ảnh khi chưa cấu hình Cloudinary.

Để đưa ảnh mẫu theo SKU lên CDN, chạy lệnh sau ở gốc dự án với Node.js 22 trở lên. File `.env` cần có `CLOUDINARY_URL` của kho đích.

```powershell
node --env-file=.env frontend/scripts/publish-catalog-images.mjs
```

Sau khi lệnh xác minh ảnh trên CDN, đặt cloud name được in ra vào `CATALOG_IMAGE_CLOUD` trong `.env` cho Compose hoặc `frontend/.env.local` khi chạy Next.js trực tiếp. Dựng lại frontend để đường dẫn ảnh mẫu chuyển đến CDN. Mặc định bản ảnh là `r1`. Khi cập nhật nội dung ảnh, dùng cùng một `CATALOG_IMAGE_RELEASE` mới như `r2` ở cả lệnh tải ảnh và bản dựng frontend. Tải lại cùng một bản sẽ giữ các ảnh đã có trên CDN.

Với kho Cloudinary tạo bằng Claimable Cloud, xác nhận quyền sở hữu trước khi bật CDN cho người dùng bên ngoài máy thiết lập. Giữ `CLOUDINARY_URL` trong môi trường backend hoặc file `.env` riêng. `CATALOG_IMAGE_CLOUD` chỉ chứa tên kho công khai. [Cloudinary Free](https://cloudinary.com/pricing) · [Claimable Cloud](https://cloudinary.com/documentation/claimable_cloud_provisioning)

### Tìm hiểu da với camera

Trang [Tìm hiểu da](http://localhost:3000/skin-assessment) có bảng hỏi công khai và hỗ trợ camera trên HTTPS hoặc localhost. Để bật phân tích ảnh với Compose, trỏ `MOC_SKIN_MODEL_DIR` trong `.env` đến thư mục kiểm tra ảnh và đặt `ROBOFLOW_API_KEY` bằng khóa riêng của workspace. Sau đó chạy:

```powershell
docker compose --profile skin up --build
```

Giá trị mặc định của `MOC_SKIN_MODEL_DIR` là `../Moc_MobileNetV3_Large` tính từ `compose.yaml`. Thư mục được gắn chỉ đọc để dùng `camera_quality.py`, `skin_quality.py` và `face_detection_yunet_2023mar.onnx` cho bước kiểm tra ảnh. Giữ kèm `LICENSE.yunet`. Next.js gọi mô hình `skin-types/1` bằng khóa phía máy chủ. [Mô hình Skin types](https://universe.roboflow.com/theaskin/skin-types)

Nếu chạy trực tiếp trên Windows, đặt `ROBOFLOW_API_KEY` trong `frontend/.env.local` và khởi động lại frontend. Từ thư mục gốc của Mộc, chạy dịch vụ kiểm tra ảnh trong terminal riêng:

```powershell
$env:MOC_SKIN_MODEL_DIR = 'D:\Moc_MobileNetV3_Large'
& "$env:MOC_SKIN_MODEL_DIR\.venv\Scripts\python.exe" -B .\skin-inference\server.py
```

Next.js mặc định gọi dịch vụ kiểm tra ảnh tại `http://127.0.0.1:8766`. Khi triển khai, đặt `SKIN_INFERENCE_URL` bên phía máy chủ nếu địa chỉ nội bộ khác. Nếu Next.js chạy trên Vercel, đặt cùng một `SKIN_RELAY_KEY` ngẫu nhiên từ 32 ký tự ở backend và Vercel để ảnh đi qua Spring Boot tới dịch vụ này. Camera và Questionnaire hoạt động độc lập. Khi người dùng đồng ý và chọn **Phân tích ảnh**, Mộc gửi ảnh đạt yêu cầu đến dịch vụ phân loại bên ngoài. Từng câu trả lời ở lại trình duyệt.

Quy tắc của Mộc dùng độ bóng nhờn ở vùng chữ T và hai má, cảm giác căng và dấu hiệu bong vảy trong hai tuần gần đây. Trang hiển thị một kết quả và tối đa ba sản phẩm từ danh mục có nhãn loại da tương ứng. Khi bảng hỏi chưa cho xu hướng rõ, trang hướng dẫn quan sát thêm. Mục **Cơ sở khoa học** liên kết nghiên cứu gốc. Mộc chưa kiểm chứng bảng hỏi hoặc cách phân tích ảnh trên người dùng Việt Nam.

## Kiểm duyệt đánh giá

Đặt `GEMINI_REVIEW_API_KEY` ở môi trường backend hoặc trong `.env` của Compose. Mặc định dùng `gemini-3.5-flash-lite` và có thể đổi bằng `GEMINI_REVIEW_MODEL`. Chỉ nội dung đánh giá được gửi đến Gemini. Nội dung có liên kết hoặc thông tin liên hệ phổ biến được giữ lại để quản trị viên xem mà không gọi Google. Với đánh giá thật, dùng dự án Gemini API có thanh toán để áp dụng chính sách dữ liệu của gói trả phí. [Chính sách dữ liệu Gemini API](https://ai.google.dev/gemini-api/terms)

Đánh giá được lưu ngay ở trạng thái ẩn, rồi kiểm duyệt ở chế độ nền với thời gian chờ 20 giây. Nếu Google chậm hoặc quá tải, Mộc thử lại tối đa bốn lần sau 1, 3, 5 và 10 phút. Khi chưa có khóa, khóa bị từ chối, hết lượt thử hoặc nội dung cần xem lại, đánh giá tiếp tục ẩn và chờ quản trị viên. Log ghi lý do thất bại, không ghi khóa hay nội dung đánh giá. Quản trị viên có thể mở mục **Đánh giá** và lọc các đánh giá đang ẩn để duyệt. Đánh giá ẩn chưa được tính vào điểm trung bình công khai.

## Kiểm tra
```text
cd backend
mvn clean verify
```
Các kiểm thử tích hợp cần PostgreSQL 16 và dùng schema `moc_test`. Đặt `TEST_DATABASE_URL`, `TEST_DATABASE_USER` và `TEST_DATABASE_PASSWORD` trỏ tới một database kiểm thử riêng trước khi chạy `mvn test`. CI tạo PostgreSQL kiểm thử tự động.
```text
cd frontend
npm ci
npm run typecheck
npm run build
```
Xem docs/VERIFICATION.md cho kết quả thực tế trong môi trường tạo mã nguồn.

## Cấu trúc
- backend/src/main/java/vn/moc/{auth,catalog,profile,recommendation,order,config,common}
- backend/src/main/resources/db/migration: schema và dữ liệu mẫu
- backend/src/test: integration tests
- frontend/src/{app,components,features,providers,lib,types}
- docs/: kiến trúc, API, kiểm thử
- compose.yaml: database, API và UI

## Giới hạn và triển khai
Xem [hướng dẫn triển khai backend trên Oracle Cloud](docs/DEPLOY_ORACLE.md) để chạy backend trên máy ảo miễn phí với frontend trên Vercel.

Đây là phần lõi full-stack, chưa phải toàn bộ chức năng luận văn. Xem docs/ARCHITECTURE.md để biết phần chưa triển khai.
Có COD và tích hợp SePay Sandbox. Các chức năng lô hàng, hạn sử dụng và email chưa được triển khai.

Khi triển khai thật, chạy trên một origin qua reverse proxy HTTPS có HSTS, và đặt `API_INTERNAL_URL` trước khi build Next.js. Bảo vệ backend và database khỏi Internet, sao lưu cả database và thư mục ảnh, và giám sát lỗi thanh toán. Chỉ đặt `AUTH_TRUSTED_IP_HEADER` khi reverse proxy ghi đè header đó và backend chỉ nhận lưu lượng qua proxy.

Bật `SPRING_PROFILES_ACTIVE=production` để bắt buộc cookie `Secure` và xác thực hai bước cho quản trị viên. Lưu `ADMIN_TOTP_SECRETS` trong trình quản lý bí mật dưới dạng JSON ánh xạ email quản trị sang khóa Base32 ngẫu nhiên 32 ký tự. Nhập khóa của từng tài khoản vào ứng dụng xác thực TOTP với cấu hình SHA-1, 6 chữ số và chu kỳ 30 giây.

Production yêu cầu `AUTH_JWT_SECRET` là khóa ngẫu nhiên ít nhất 32 byte, mã hóa Base64. Lưu khóa trong trình quản lý bí mật và dùng cùng một khóa cho các backend instance của cùng môi trường. Khi thay khóa hoặc chuyển từ cookie phiên cũ sang JWT, người dùng cần đăng nhập lại.

Đơn SePay mới mặc định giữ tồn kho trong 30 phút (`ONLINE_PAYMENT_HOLD_MINUTES=30`). Đơn đã nhận một phần tiền, có giao dịch đang xác minh hoặc có báo cáo thanh toán lỗi đang mở được giữ để đối chiếu. Khi đơn hết hạn, tồn kho được trả lại và voucher gốc có thể dùng lại nếu còn hạn.

Khách có thể đặt hàng với COD hoặc SePay (khi được bật). Mặc định mỗi IP có thể gửi 60 yêu cầu đặt đơn khách trong 10 phút (`GUEST_ORDER_IP_LIMIT=60`). Khách dùng trình duyệt đã đặt đơn để xem xác nhận và có thể đăng nhập từ đó để thêm đơn vào lịch sử.

Khách có thể đánh giá và gửi yêu cầu đổi trả sau khi đơn được ghi nhận đã giao. Thời hạn gửi yêu cầu đổi trả mặc định là 7 ngày kể từ lúc nhận sản phẩm. Với sản phẩm thay thế, thời hạn tính từ lúc shipper xác nhận đã giao hàng thay thế. Có thể chỉnh bằng `EXCHANGE_WINDOW_DAYS` (1–365 ngày). Đặt `EXCHANGE_WINDOW_MINUTES` lớn hơn 0 để thử thời hạn theo phút. Đặt lại 0 để dùng thời hạn theo ngày.

### SePay VA qua webhook

Đặt `SEPAY_VA_ENABLED=true`, `SEPAY_VA_API_TOKEN`, `SEPAY_VA_BANK_ACCOUNT_ID` và `SEPAY_VA_WEBHOOK_KEY` cho tài khoản Sandbox. Trong SePay, tạo webhook **Có tiền vào** cho đúng tài khoản ngân hàng và giao dịch VA. Chọn nội dung JSON, xác thực **API Key**, dùng cùng khóa bí mật và trỏ tới `https://<origin>/api/payments/sepay/va-webhook`. Bật gửi lại khi máy chủ trả lỗi. Có thể dùng chức năng mô phỏng giao dịch để kiểm tra. [Hướng dẫn webhook SePay](https://docs.sepay.vn/tich-hop-webhooks.html)

Khi chuyển từ phiên bản trước, phát lại webhook cho các giao dịch VA đang chờ đối soát. Admin mở **Đơn hàng → Chỉ đơn cần xử lý** để kiểm tra chênh lệch, giao dịch đến muộn hoặc sự kiện chưa xác minh. Trang đơn có nút **Kiểm tra thanh toán** để đọc trạng thái mới. SePay Checkout tiếp tục nhận IPN tại `/api/payments/sepay/ipn`.

### Thông tin công khai ở footer

Đặt các biến `NEXT_PUBLIC_MOC_*` theo `.env.example` khi dùng Compose hoặc `frontend/.env.example` khi chạy Next.js trực tiếp. Dùng liên kết HTTPS chính thức của Mộc cho Facebook, Zalo và Messenger. `NEXT_PUBLIC_MOC_PHONE` là số được công bố cho khách. Chỉ điền `NEXT_PUBLIC_MOC_DMCA_URL` khi có liên kết chứng nhận bảo vệ của chính website trên DMCA.com. Dựng lại frontend sau khi đổi các giá trị này.

### Phiếu nhập và đổi hàng

Mở **Quản trị → Phiếu nhập**, chọn nhà cung cấp rồi chọn các sản phẩm và số lượng cần nhập. Nếu SKU chưa có, tạo sản phẩm và gán nhà cung cấp trong mục **Sản phẩm** trước. Ghi phiếu sẽ cộng số lượng vào tồn kho và lưu tên nhà cung cấp trong lịch sử phiếu.

Khách có thể chọn sản phẩm và số lượng cần đổi trên trang chi tiết đơn đã giao trong thời hạn đổi trả. Admin duyệt trong mục **Đổi hàng**, cung cấp hướng dẫn gửi lại và xác nhận khi đã gửi hàng thay thế. Reverse proxy cần cho phép yêu cầu multipart đến 30 MiB cho minh chứng đổi hàng.

Sau khi duyệt, khách có thể tải PDF vận đơn trả hàng **REVERSE** và admin có thể tải PDF vận đơn gửi hàng thay thế. Nhãn **Mộc Shipping** dùng cho luồng vận chuyển giả lập và hiển thị địa chỉ kho mẫu khi chưa cấu hình. Đặt `EXCHANGE_WAREHOUSE_ADDRESS` và `EXCHANGE_WAREHOUSE_PHONE` để in thông tin kho của cửa hàng.

Admin có thể tải PDF vận đơn giao đi ở chi tiết đơn hoặc màn hình phân công ngay sau khi xác nhận đơn.

Sản phẩm minh họa dùng ảnh catalog và hình chai dự phòng vẽ CSS, không cần tải ảnh ngoài. Frontend dùng font hệ thống dự phòng để build không phụ thuộc Google Fonts.
