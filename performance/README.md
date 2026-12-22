# Kiểm thử tải Mộc

Cần PowerShell 7, JAVA_HOME trỏ vào JDK 21, JMeter 5.6.3, PostgreSQL 16 có bộ công cụ dòng lệnh trong PATH và JAR đã đóng gói từ backend. Dùng PostgreSQL riêng tại 127.0.0.1 cổng 55489, tài khoản moc có quyền tạo database. Chạy từ thư mục gốc dự án. Ví dụ tạo cụm tạm trên máy cá nhân với quyền truy cập chỉ qua loopback, không chứa dữ liệu thật. Dừng sau khi chạy.

~~~powershell
$pg = Join-Path $env:TEMP ("moc-pg-" + [guid]::NewGuid())
initdb -D $pg -U moc -E UTF8 --locale=C -A trust
pg_ctl -D $pg -l "$pg/server.log" -o "-p 55489 -h 127.0.0.1" start
try {
  ./performance/run.ps1 -JMeterHome "$HOME/Downloads/apache-jmeter-5.6.3/apache-jmeter-5.6.3" -Users 30 -Loops 5
} finally {
  pg_ctl -D $pg stop
}
~~~

Script tạo database có tên ngẫu nhiên, khởi động API 127.0.0.1:18089 với SePay tắt, kiểm tra tiến trình, đặt tồn kho sản phẩm 1 về một và chạy hai giai đoạn. Kết thúc sẽ dừng API thử, xóa database vừa tạo và giữ báo cáo trong thư mục moc-load-* dưới TEMP hoặc đường dẫn mới truyền bằng -Result.

1. 30 người dùng ảo tăng dần trong 3 giây, mỗi người lặp 5 lần danh sách, tìm kiếm, chi tiết và báo giá.
2. 50 khách gửi yêu cầu COD cho cùng sản phẩm, không tăng dần. Chỉ 1 phản hồi 201 được phép. 49 phản hồi 400 phải đúng lỗi không đủ tồn kho. Script kiểm tra thêm số đơn trong PostgreSQL bằng 1 và tồn kho bằng 0.

Xem report/index.html, samples.jtl và checks.txt. P95 là thời gian mà 95% yêu cầu hoàn thành trong giới hạn đó. P95 của nhóm tranh mua bao gồm các lượt bị từ chối đúng nghiệp vụ. Đây là phép đo ngắn trên máy cục bộ gồm cả thời gian khởi động nóng của JVM, không suy ra công suất production.

## Phục hồi đơn hàng

Khi API trả 503, kiểm tra lịch sử trước khi thử lại. Nếu gửi lại cùng đơn, giữ nguyên requestKey và mã X-Guest-Checkout của khách vãng lai. Không tạo mã mới khi chưa rõ kết quả lần trước.

Đối soát VA do admin yêu cầu lưu số lần lỗi tại sepay_va_order.manual_failures. Sau lỗi liên tiếp, chờ 30, 60, 120 và 240 giây. Sau lần lỗi thứ 5, kiểm tra last_error và yêu cầu đối soát lại từ trang quản trị khi SePay ổn định. Webhook có bộ đếm riêng tối đa 10 lần. Nếu backend dừng giữa chừng, tác vụ được nhận lại khi hết hạn giữ việc 5 phút. Luôn đối chiếu giao dịch trước khi xử lý thủ công.
