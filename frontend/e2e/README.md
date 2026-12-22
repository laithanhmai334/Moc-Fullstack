# Kiểm thử Mộc với Playwright

Chạy từ thư mục `frontend`. Dùng Next.js và Spring Boot trỏ vào PostgreSQL kiểm thử riêng đã chạy Flyway. Dữ liệu mẫu cần có danh mục, loại da và nhà cung cấp. Dùng một Admin tổng hợp trên profile phát triển. Bộ test tự tạo khách hàng, shipper, sản phẩm, đơn và bằng chứng giao nhận giả. Các bản ghi được giữ trong database kiểm thử để tiện kiểm tra.

```powershell
npm ci
npx playwright install chromium
$env:E2E_BASE_URL = "http://localhost:3000"
$env:E2E_ADMIN_EMAIL = $env:ADMIN_EMAIL
$env:E2E_ADMIN_PASSWORD = $env:ADMIN_PASSWORD
npm run test:e2e
```

`E2E_BASE_URL` là địa chỉ frontend. Các test API cũng đi qua proxy cùng origin `/api`. Nếu dựng riêng hai dịch vụ, đặt `API_INTERNAL_URL` của Next.js trỏ đúng API thử nghiệm. Thiết lập mật khẩu bằng biến môi trường. Giữ báo cáo chạy thử, dữ liệu thử và tệp môi trường ngoài Git.

| Module | Kịch bản |
| --- | --- |
| `catalog.spec.ts` | Tìm sản phẩm, mở chi tiết, đánh giá da bằng bảng hỏi |
| `guest.spec.ts` | Đặt COD từ trình duyệt, hủy, kiểm tra cookie đơn và liên kết tài khoản |
| `customer.spec.ts` | Đăng ký, đăng nhập, đăng xuất, yêu cầu khôi phục tài khoản, hồ sơ da, gợi ý, địa chỉ, báo giá, lịch sử, hủy và quyền truy cập đơn |
| `admin.spec.ts` | Phân quyền, tùy chọn danh mục, CSV đến xuất bản, nhập kho và thử lại phiếu, tài khoản khách hàng, quảng cáo, báo cáo |
| `shipper.spec.ts` | Phân công, vận đơn PDF, ảnh bàn giao, COD, cả bốn nhánh giao thất bại, đối soát và lương |
| `staff-ui.spec.ts` | Admin xác nhận đơn và Shipper giao COD có ảnh qua trình duyệt |
| `after-sale.spec.ts` | Đổi hàng qua cả ba vai trò, từ chối, hủy trước khi lấy, giữ và nhả tồn, đánh giá xác minh, ẩn đánh giá |
| `payment.spec.ts` | Phương thức thanh toán, chờ tiền và hủy, IPN tổng hợp đúng hoặc sai số tiền, IPN lặp lại và tiền về sau hủy |

```powershell
npm run test:e2e -- --list
npm run test:e2e -- e2e/shipper.spec.ts
npm run test:e2e -- e2e/guest.spec.ts --headed
```

Đặt `E2E_SEPAY_SANDBOX=1` khi môi trường đã bật **SePay Sandbox** để chạy ca chờ thanh toán và hủy. Để chạy thêm các ca IPN tổng hợp, dùng **SePay Checkout cục bộ** với `SEPAY_ENABLED=true`, `SEPAY_VA_ENABLED=false`, thông tin merchant thử nghiệm và `E2E_SEPAY_IPN_SECRET` trùng `SEPAY_IPN_SECRET` của backend thử nghiệm. Các ca này gửi thông báo giả vào API Mộc và không gửi tiền.

Webhook VA và hoàn tiền qua nhà cung cấp, email đặt lại mật khẩu qua SMTP, MFA production và phân tích ảnh qua Roboflow cần môi trường tích hợp riêng.

Bộ test chạy tuần tự mặc định. Nếu chạy lại nhiều lần trong một giờ, dùng database kiểm thử mới hoặc điều chỉnh giới hạn đăng ký của môi trường thử qua `moc.auth.register-ip-limit`. Trace, video và ảnh chụp được tắt.
