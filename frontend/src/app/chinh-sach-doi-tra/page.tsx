import type { Metadata } from "next";
import Link from "next/link";
import styles from "../store-policy.module.css";

export const metadata: Metadata = { title: "Chính sách đổi trả | Mộc" };

export default function ReturnsPage() {
  return (
    <main className={styles.policy}>
      <h1>Chính sách đổi trả</h1>
      <p>
        Mộc nhận yêu cầu đổi sản phẩm từ trang chi tiết đơn đã giao. Bạn có thể
        xem sản phẩm đủ điều kiện và hạn gửi yêu cầu của từng sản phẩm ngay
        trong đơn.
      </p>

      <h2>Gửi yêu cầu đổi hàng</h2>
      <ol>
        <li>
          Đăng nhập và mở đơn đã giao trong{" "}
          <Link href="/orders">Đơn hàng của bạn</Link>. Nếu đặt hàng với tư cách
          khách, mở lại đơn trên trình duyệt đã đặt rồi thêm đơn vào tài khoản.
        </li>
        <li>
          Chọn sản phẩm, số lượng cần đổi và sản phẩm thay thế theo lựa chọn
          hiển thị.
        </li>
        <li>
          Nhập lý do, đính kèm minh chứng nếu cần và gửi yêu cầu trước hạn hiển
          thị trong chi tiết đơn.
        </li>
      </ol>

      <h2>Gửi lại sản phẩm và nhận hàng thay thế</h2>
      <p>
        Mộc xem xét yêu cầu trước khi sắp xếp nhận hàng trả. Theo dõi trạng thái
        duyệt, lịch lấy hàng và ngày giao sản phẩm thay thế trong chi tiết đơn.
      </p>

      <h2>Hoàn tiền</h2>
      <p>
        Yêu cầu đổi hàng được xử lý theo quy trình nhận lại sản phẩm và giao
        hàng thay thế. Với đơn đã hủy và có khoản chuyển cần xử lý, bạn có thể
        theo dõi trạng thái đối soát hoặc hoàn tiền trong chi tiết đơn.
      </p>
    </main>
  );
}
