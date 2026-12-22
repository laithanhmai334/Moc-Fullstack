"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { useStore } from "@/providers/StoreProvider";
import { needsStaffReview } from "@/lib/login-navigation";
import { LoginLink } from "@/features/auth/LoginLink";
import { NotificationBell } from "@/features/notifications/NotificationBell";
import { BrandLogo } from "./BrandLogo";
export function Header() {
  const { user, ready, sessionUnavailable, cart, cartAddition, logout, notify } = useStore();
  const pathname = usePathname();
  const cartIcon = useRef<SVGSVGElement>(null);
  const cartQuantity = cart.reduce((sum, line) => sum + line.quantity, 0);
  const guestOrderId = !user ? pathname.match(/^\/guest-order\/([1-9]\d{0,18})$/)?.[1] : undefined;
  const notificationBell = ready && !sessionUnavailable && (
    <NotificationBell key={user ? `${user.role}:${user.id}` : guestOrderId ?? "guest"}
      role={user?.role ?? "GUEST"} guestOrderId={guestOrderId} />
  );

  useEffect(() => {
    const icon = cartIcon.current;
    if (!cartAddition || !icon || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    if (icon.getAnimations().some((animation) => animation.playState === "running")) return;
    icon.animate(
      [
        { transform: "scale(1)" },
        { transform: "translateY(-2px) scale(1.12)", offset: 0.38 },
        { transform: "scale(1)" },
      ],
      { duration: 200, easing: "cubic-bezier(0.23, 1, 0.32, 1)" },
    );
  }, [cartAddition]);

  const accountLink = user?.role === "CUSTOMER" && (
    <Link
      href="/account"
      className="cartbtn"
      aria-label="Tài khoản"
      aria-current={pathname === "/account" ? "page" : undefined}
      title="Tài khoản"
    >
      <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor"
        strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <circle cx="12" cy="8" r="3.5" />
        <path d="M5 20v-1a7 7 0 0 1 14 0v1" />
      </svg>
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
        {user.role !== "ADMIN" && pathname !== "/staff" && <Link className="chip" href="/staff">Hồ sơ & ca làm</Link>}
        {!needsStaffReview(user) && notificationBell}
        {logoutButton}
      </div>
    );
  }

  return (
    <>
      <div className="announcement">
        MỘT CHÚT CHĂM CHÚT, MỘT LÀN DA HẠNH PHÚC.
      </div>
      <header className="storefront-header">
        <BrandLogo />
        <nav aria-label="Điều hướng">
          <Link href="/products">Cửa hàng</Link>
          <Link href="/skin-assessment">Tìm hiểu da</Link>
          <Link href="/orders">Đơn hàng</Link>
        </nav>
        <div className="header-actions">
          {user ? (
            logoutButton
          ) : ready && !sessionUnavailable && pathname !== "/login" ? (
            <LoginLink>Đăng nhập</LoginLink>
          ) : null}
          {accountLink}
          {notificationBell}
          <Link
            className="cartbtn"
            href="/cart"
            aria-label={`Giỏ hàng, ${cartQuantity} sản phẩm`}
            aria-current={pathname === "/cart" ? "page" : undefined}
            title="Giỏ hàng"
          >
            <svg
              ref={cartIcon}
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="1.5"
              strokeLinecap="round"
              strokeLinejoin="round"
              aria-hidden="true"
            >
              <path d="M2.5 4H5l2.1 10.2a1.4 1.4 0 0 0 1.4 1.1h9.6a1.4 1.4 0 0 0 1.4-1.1L21 7.5H5.7" />
              <circle cx="9" cy="19.5" r="1.25" />
              <circle cx="18" cy="19.5" r="1.25" />
            </svg>
            {cartQuantity > 0 && (
              <span className="cartbtn-count" aria-hidden="true">
                {cartQuantity > 99 ? "99+" : cartQuantity}
              </span>
            )}
          </Link>
        </div>
      </header>
      <nav className="mobile-nav" aria-label="Điều hướng di động">
        <Link href="/products">Sản phẩm</Link>
        <Link href="/skin-assessment">Tìm hiểu da</Link>
        <Link href="/orders">Đơn hàng</Link>
      </nav>
    </>
  );
}
