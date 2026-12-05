# Database

| Table | Purpose |
| --- | --- |
| app_user | Tài khoản và vai trò, email duy nhất, mật khẩu BCrypt |
| auth_session | Hash token đăng nhập và thời hạn 7 ngày |
| product | Danh mục sản phẩm, giá, tồn kho, thuộc tính gợi ý |
| skin_profile | Một hồ sơ da cho mỗi tài khoản |
| shop_order | Người mua, giao nhận, tổng tiền, trạng thái, request key |
| order_item | Snapshot tên sản phẩm, giá mua và số lượng |

```mermaid
erDiagram
 APP_USER ||--o{ AUTH_SESSION : has
 APP_USER ||--o| SKIN_PROFILE : has
 APP_USER ||--o{ SHOP_ORDER : places
 SHOP_ORDER ||--|{ ORDER_ITEM : contains
 PRODUCT ||--o{ ORDER_ITEM : references
```

Tiền lưu bằng BIGINT theo VND, không dùng float. Thời gian lưu có múi giờ và API trả offset.
Giá và tên trong order_item là snapshot để đơn cũ không đổi khi admin chỉnh sản phẩm.
Không xóa cứng sản phẩm đã có đơn; dùng active=false.

Một transaction đặt hàng khóa hàng user (chống cùng request key chạy song song), tìm request key cũ, khóa product theo ID tăng dần, kiểm tra stock, tạo đơn và chi tiết, trừ kho rồi commit.
Không đủ hàng ở bất kỳ dòng nào thì rollback toàn bộ. Ràng buộc UNIQUE(user_id,request_key) bảo vệ thêm ở database.

Migration V22 thêm danh sách loại da quản trị trong `skin_type`. Dữ liệu sản phẩm vẫn dùng nhãn phân cách bằng dấu phẩy để đọc được dữ liệu cũ. Đổi tên loại da cập nhật sản phẩm và hồ sơ da đã gắn.

`stock_receipt` và `stock_receipt_line` lưu phiếu nhập và snapshot dòng hàng. `order_exchange`, `order_exchange_line` và `order_exchange_evidence` lưu yêu cầu đổi, số lượng và minh chứng. `sepay_va_webhook` lưu sự kiện SePay và khóa chống trùng theo ID giao dịch. `app_user.enabled` và `verified_order_review.visible` mặc định bật cho dữ liệu hiện có.
