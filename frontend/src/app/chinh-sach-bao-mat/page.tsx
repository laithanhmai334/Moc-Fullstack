import type { Metadata } from "next";
import Link from "next/link";
import styles from "../store-policy.module.css";

export const metadata: Metadata = { title: "Chính sách bảo mật" };

export default function PrivacyPage() {
  return (
    <main className={styles.policy}>
      <h1>Chính sách bảo mật</h1>
      <p>
        Mộc là cửa hàng minh họa phục vụ học tập. Trang này mô tả cách website
        xử lý thông tin khi bạn sử dụng tài khoản, đặt đơn và tìm hiểu làn da.
      </p>

      <h2>Thông tin bạn cung cấp</h2>
      <ul>
        <li>
          Tên và email dùng để tạo và quản lý tài khoản. Mật khẩu tài khoản được
          lưu dưới dạng băm.
        </li>
        <li>
          Thông tin người nhận, số điện thoại, địa chỉ và chi tiết đơn hàng dùng
          để xử lý thanh toán, giao hàng và đổi hàng. Người giao hàng được phân
          công có thể xem thông tin cần thiết để giao hoặc nhận lại hàng.
        </li>
        <li>
          Thông tin bạn lưu trong hồ sơ chăm sóc da dùng để gợi ý sản phẩm phù
          hợp.
        </li>
      </ul>

      <h2>Cookie và dữ liệu trên trình duyệt</h2>
      <p>
        Cookie giúp duy trì phiên đăng nhập, bảo vệ thao tác gửi dữ liệu và cho
        phép trình duyệt mở lại đơn đặt với tư cách khách. Giỏ hàng được lưu
        trong trình duyệt. Xóa dữ liệu của website có thể làm mất giỏ hàng và
        quyền mở lại đơn khách chưa gắn vào tài khoản trên trình duyệt đó.
      </p>

      <h2>Thanh toán và ảnh đánh giá da</h2>
      <p>
        Khi bạn chọn chuyển khoản thử nghiệm, Mộc dùng SePay Sandbox để tạo và
        đối soát giao dịch.
      </p>
      <p>
        Bảng câu hỏi đánh giá da được xử lý trong trình duyệt. Nếu bạn chọn dùng
        ảnh và đồng ý gửi ảnh để phân tích, Mộc kiểm tra chất lượng rồi gửi ảnh
        đạt yêu cầu đến Roboflow. Tính năng đánh giá da bằng ảnh không lưu ảnh
        vào cơ sở dữ liệu của Mộc.
      </p>

      <h2>Đánh giá sản phẩm</h2>
      <p>
        Mộc lưu số sao và nội dung đánh giá, đồng thời dùng thông tin đơn hàng
        để xác minh bạn đã nhận sản phẩm. Khi bật kiểm duyệt tự động, Mộc chỉ gửi
        phần nội dung đánh giá đến Google Gemini để kiểm tra trước khi công khai.
        Đánh giá đã công khai có thể hiển thị phần tên cuối trong tên tài khoản của bạn.
        Nội dung chờ duyệt được hiển thị cho bạn và quản trị viên phụ trách.
      </p>

      <h2>Xem và cập nhật thông tin</h2>
      <p>
        Bạn có thể xem <Link href="/orders">đơn hàng của mình</Link> và cập nhật{" "}
        <Link href="/account">thông tin giao hàng</Link>. Các kênh hỗ trợ được
        công bố ở mục <a href="#lien-he-moc">Liên hệ</a> cuối trang.
      </p>
    </main>
  );
}
