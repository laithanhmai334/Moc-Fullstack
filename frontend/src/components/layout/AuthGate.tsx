"use client";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { ReactNode, useEffect } from "react";
import { useStore } from "@/providers/StoreProvider";
export function AuthGate({
  children,
  admin = false,
  redirectGuests = false,
}: {
  children: ReactNode;
  admin?: boolean;
  redirectGuests?: boolean;
}) {
  const { user, ready, sessionUnavailable, reloadUser } = useStore();
  const pathname = usePathname();
  const router = useRouter();
  useEffect(() => {
    if (ready && !sessionUnavailable && !user && redirectGuests) router.replace(`/login?next=${encodeURIComponent(pathname)}`);
  }, [pathname, ready, redirectGuests, router, sessionUnavailable, user]);
  if (sessionUnavailable && !user) return (
    <div className="form-card">
      <p role="status">Không kết nối được để kiểm tra phiên đăng nhập.</p>
      <button className="chip" type="button" onClick={() => { void reloadUser().catch(() => {}); }}>Thử lại</button>
    </div>
  );
  if (!ready) return <p>Đang kiểm tra phiên đăng nhập…</p>;
  if (!user)
    return (
      <div className="form-card">
        <h2>Đăng nhập để tiếp tục</h2>
        <Link className="primary" href={{ pathname: "/login", query: { next: pathname } }}>
          Đăng nhập / Đăng ký
        </Link>
      </div>
    );
  if (admin && user.role !== "ADMIN")
    return <p className="error">Khu vực dành cho quản trị viên.</p>;
  return children;
}
