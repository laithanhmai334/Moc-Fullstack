"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useStore } from "@/providers/StoreProvider";
export function Header() {
  const { user, ready, sessionUnavailable, cart, logout, notify } = useStore();
  const pathname = usePathname();
  const accountLink = user?.role === "CUSTOMER" && (
    <Link
      href="/account"
      aria-current={pathname === "/account" ? "page" : undefined}
    >
      Tài khoản
    </Link>
  );
  const logoutButton = (
    <button
      type="button"
      className="chip"
      onClick={() => logout().catch((e) => notify(e.message))}
    >
      Đăng xuất
    </button>
  );

  if (user && user.role !== "CUSTOMER") {
    return (
      <div className="header-actions staff-account-actions">
        <Link
          className="chip profile-icon"
          href="/profile"
          aria-label="Hồ sơ khách hàng"
          title="Hồ sơ khách hàng"
        >
          <svg
            width="20"
            height="20"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.5"
            strokeLinecap="round"
            aria-hidden="true"
          >
            <circle cx="12" cy="8" r="3.5" />
            <path d="M5 20v-1a7 7 0 0 1 14 0v1" />
          </svg>
        </Link>
        {logoutButton}
      </div>
    );
  }

  return (
    <>
      <div className="announcement">
        MỘT CHÚT CHĂM CHÚT, MỘT LÀN DA HẠNH PHÚC.
      </div>
      <header>
        <Link href="/" className="logo">
          mộc<span>SKIN & SOUL</span>
        </Link>
        <nav aria-label="Điều hướng">
          <Link href="/products">Cửa hàng</Link>
          <Link href="/skin-assessment">Tìm hiểu da</Link>
          <Link href="/orders">Đơn hàng</Link>
          {accountLink}
        </nav>
        <div className="header-actions">
          {user ? (
            logoutButton
          ) : ready && !sessionUnavailable ? (
            <Link href="/login">Đăng nhập</Link>
          ) : null}
          <Link className="cartbtn" href="/cart">
            Giỏ hàng ({cart.reduce((n, x) => n + x.quantity, 0)}) ↗
          </Link>
        </div>
      </header>
      <nav className="mobile-nav" aria-label="Điều hướng di động">
        <Link href="/products">Sản phẩm</Link>
        <Link href="/skin-assessment">Tìm hiểu da</Link>
        <Link href="/orders">Đơn hàng</Link>
        {accountLink}
      </nav>
    </>
  );
}
