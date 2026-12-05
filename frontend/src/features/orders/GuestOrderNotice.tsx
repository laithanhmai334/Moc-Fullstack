import Link from "next/link";

export function GuestOrderNotice({ returnTo, delivered = false }: { returnTo: string; delivered?: boolean }) {
  if (delivered) {
    return (
      <aside className="guest-order-notice" aria-label="Đổi hàng và đánh giá sản phẩm">
        <strong>Bạn đã nhận được đơn hàng</strong>
        <p>Đăng ký hoặc đăng nhập trên trình duyệt này, rồi thêm đơn vào tài khoản để yêu cầu đổi hàng hoặc đánh giá sản phẩm đã mua.</p>
        <div className="guest-order-notice-actions">
          <Link className="chip" href={{ pathname: "/login", query: { next: returnTo, mode: "register" } }}>Đăng ký</Link>
          <Link className="chip" href={{ pathname: "/login", query: { next: returnTo } }}>Đăng nhập</Link>
        </div>
      </aside>
    );
  }

  return (
    <aside className="guest-order-notice" aria-label="Quyền xem đơn hàng khi chưa đăng nhập">
      <strong>Đơn hàng đặt khi chưa đăng nhập</strong>
      <p>Mộc lưu đơn trên hệ thống. Quyền xem đơn nằm trong cookie của trình duyệt đã đặt hàng, có thời hạn 30 ngày. Bạn có thể mất quyền xem nếu xóa cookie hoặc chuyển sang trình duyệt hay thiết bị khác.</p>
      <p>Đăng nhập ngay trên trình duyệt này, rồi chọn thêm đơn vào tài khoản để xem lại trên thiết bị khác.</p>
      <Link className="chip" href={{ pathname: "/login", query: { next: returnTo } }}>Đăng nhập để lưu đơn</Link>
    </aside>
  );
}
