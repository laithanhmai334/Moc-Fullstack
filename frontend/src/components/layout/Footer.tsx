import Link from "next/link";
import {
  dmcaStatusUrl,
  storefrontPhone,
  storefrontSocials,
} from "@/lib/storefront-contact";
import styles from "./footer.module.css";

export function Footer() {
  return (
    <footer className={styles.footer}>
      <div className={styles.inner}>
        <div className={styles.directory}>
          <div className={styles.brand}>
            <Link
              className={styles.wordmark}
              href="/"
              aria-label="Mộc – Trang chủ"
            >
              mộc<span>SKIN &amp; SOUL</span>
            </Link>
            <p>
              Khám phá sản phẩm theo loại da và tìm chu trình chăm sóc phù hợp
              với thói quen hằng ngày của bạn.
            </p>
          </div>

          <nav className={styles.navigation} aria-labelledby="footer-shopping">
            <h2 id="footer-shopping">Mua sắm</h2>
            <ul>
              <li>
                <Link href="/products">Tất cả sản phẩm</Link>
              </li>
              <li>
                <Link href="/skin-assessment">Tìm hiểu làn da</Link>
              </li>
              <li>
                <Link href="/cart">Giỏ hàng</Link>
              </li>
            </ul>
          </nav>

          <nav className={styles.navigation} aria-labelledby="footer-support">
            <h2 id="footer-support">Hỗ trợ đơn hàng</h2>
            <ul>
              <li>
                <Link href="/orders">Xem đơn hàng</Link>
              </li>
              <li>
                <Link href="/profile">Hồ sơ chăm sóc da</Link>
              </li>
            </ul>
            <p>Để yêu cầu đổi hàng, mở chi tiết đơn đã giao trong tài khoản.</p>
          </nav>

          <section
            className={styles.delivery}
            aria-labelledby="footer-delivery"
          >
            <h2 id="footer-delivery">Giao hàng &amp; thanh toán</h2>
            <dl>
              <div>
                <dt>Giao hàng</dt>
                <dd>
                  Xem thời gian giao dự kiến tại giỏ hàng trước khi đặt đơn.
                </dd>
              </div>
              <div>
                <dt>Thanh toán</dt>
                <dd>
                  Thanh toán khi nhận hàng (COD). Tùy chọn SePay trong giỏ hàng
                  dành cho chuyển khoản thử nghiệm.
                </dd>
              </div>
            </dl>
          </section>
        </div>

        <div className={styles.resources}>
          <nav className={styles.navigation} aria-labelledby="footer-policies">
            <h2 id="footer-policies">Chính sách</h2>
            <ul>
              <li>
                <Link href="/chinh-sach-bao-mat">Chính sách bảo mật</Link>
              </li>
              <li>
                <Link href="/chinh-sach-doi-tra">Chính sách đổi trả</Link>
              </li>
            </ul>
          </nav>

          <section aria-labelledby="footer-services">
            <h2 id="footer-services">Đối tác &amp; dịch vụ</h2>
            <dl className={styles.services}>
              <div>
                <dt>SePay Sandbox</dt>
                <dd>Chuyển khoản thử nghiệm</dd>
              </div>
              <div>
                <dt>Roboflow</dt>
                <dd>Phân tích ảnh da khi bạn đồng ý</dd>
              </div>
            </dl>
          </section>

          <section id="lien-he-moc" aria-labelledby="footer-contact">
            <h2 id="footer-contact">Liên hệ</h2>
            <ul className={styles.socials}>
              {storefrontSocials.map(({ label, href }) => (
                <li key={label}>
                  {href ? (
                    <a href={href} className={styles.channel}>
                      {label}
                    </a>
                  ) : (
                    <span className={styles.channel}>{label}</span>
                  )}
                </li>
              ))}
            </ul>
            {storefrontSocials.some(({ href }) => !href) && (
              <p className={styles.contactNote}>
                Các kênh chưa có liên kết đang chờ công bố.
              </p>
            )}
            <p className={styles.phone}>
              Điện thoại{" "}
              {storefrontPhone ? (
                <a href={storefrontPhone.href}>{storefrontPhone.label}</a>
              ) : (
                <span>· Chưa công bố</span>
              )}
            </p>
          </section>
        </div>

        <div className={styles.bottom}>
          <p>© 2026 Mộc · Dự án học tập, danh mục sản phẩm minh họa.</p>
          <p>Gợi ý hỗ trợ mua sắm, không thay thế tư vấn da liễu.</p>
          {dmcaStatusUrl ? (
            <a className={styles.dmca} href={dmcaStatusUrl}>
              DMCA Protected
            </a>
          ) : (
            <span className={styles.dmca}>DMCA · Chưa xác minh</span>
          )}
        </div>
      </div>
    </footer>
  );
}
