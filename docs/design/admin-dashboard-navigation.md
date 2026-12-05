# Điều hướng khu vực quản trị Mộc

## Mẫu điều hướng tham khảo

- **Thanh điều hướng bên trái trên màn hình rộng.** Carbon đặt điều hướng sản phẩm ở cạnh trái, khuyến nghị dùng khi có hơn năm mục hoặc khi người dùng thường xuyên chuyển giữa các mục. Mẫu này cho phép kết hợp liên kết trực tiếp với nhóm điều hướng và giới hạn cấu trúc ở hai cấp. [IBM Carbon · UI shell left panel](https://www.carbondesignsystem.com/building-blocks/core/components/ui-shell-left-panel/guidelines#behavior)
- **Thu gọn trên màn hình hẹp.** Atlassian thu gọn thanh bên khi thiếu chỗ và cho mở lại dưới dạng bảng phủ bằng nút ở đầu trang. W3C khuyến nghị giữ nguyên nhãn, thứ tự và đích đến khi đổi kích thước màn hình. Chọn điểm chuyển bố cục theo chiều rộng mà các màn hình quản trị Mộc cần để thao tác. [Atlassian · Layout](https://atlassian.design/components/navigation-system/layout/usage#behavior), [W3C WAI · Responsive design](https://www.w3.org/WAI/tutorials/menus/structure/#responsive-design)

## Áp dụng cho Mộc

Giữ thanh bên hiện diện trên các trang quản trị ở màn hình rộng. Mỗi nhóm có thể mở hoặc thu gọn, và nhóm chứa mục đang xem tự mở. Ở chiều rộng từ 960 CSS px trở xuống, nút **Menu quản trị** mở danh sách ngay trong bố cục trang. Cấu trúc sau gom chín đích đến theo công việc và dùng các URL hiện có. [Mã điều hướng](../../frontend/src/features/admin/AdminNavigation.tsx)

| Nhóm | Các mục theo thứ tự |
| --- | --- |
| Vận hành | Đơn hàng (`/admin?tab=orders`), Phân công giao hàng (`/admin/deliveries`), Đổi hàng (`/admin?tab=exchanges`) |
| Danh mục & kho | Sản phẩm (`/admin`), Phiếu nhập kho (`/admin?tab=stock`), Danh mục & loại da (`/admin?tab=options`) |
| Khách hàng & đánh giá | Khách hàng (`/admin?tab=customers`), Đánh giá (`/admin?tab=reviews`) |
| Liên kết riêng | Báo cáo (`/admin?tab=reports`) |

- **Vị trí hiện tại.** Làm nổi bật một mục bằng nền và độ đậm chữ, với dấu hiệu lấy nét riêng cho bàn phím. Dùng `aria-current="page"` khi mục trỏ đến trang hiện tại. Khi mở URL chi tiết, giữ mục tương ứng sáng và dùng `aria-current="location"` cho Đơn hàng hoặc Đổi hàng để thể hiện vị trí trong khu vực quản trị. [W3C · WAI-ARIA 1.2, aria-current](https://www.w3.org/TR/wai-aria-1.2/#aria-current), [WCAG 2.2 · Focus Visible](https://www.w3.org/TR/WCAG22/#focus-visible)
- **Bàn phím và trình đọc màn hình.** Danh sách liên kết có nhãn điều hướng. Các nhóm dùng `<details>` và `<summary>` để hỗ trợ thao tác mở và đóng bằng bàn phím. Nút **Menu quản trị** báo trạng thái qua `aria-expanded`. Phím Escape đóng danh sách và trả tiêu điểm về nút. [W3C APG · Disclosure navigation](https://www.w3.org/WAI/ARIA/apg/patterns/disclosure/examples/disclosure-navigation/)
- **Kiểm tra bố cục hẹp.** Ở chiều rộng tương đương 320 CSS px, kiểm tra nút mở và việc truy cập đầy đủ các mục bằng bàn phím. Thử mở trực tiếp trang chi tiết và chuyển giữa các mục ở cả hai bố cục để xác nhận vị trí hiện tại và thứ tự nhất quán. [WCAG 2.2 · Reflow](https://www.w3.org/TR/WCAG22/#reflow), [WCAG 2.2 · Consistent Navigation](https://www.w3.org/TR/WCAG22/#consistent-navigation)
