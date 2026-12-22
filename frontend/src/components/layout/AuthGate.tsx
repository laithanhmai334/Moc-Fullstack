"use client";
import { usePathname, useRouter } from "next/navigation";
import { ReactNode, useEffect } from "react";
import { LoginLink } from "@/features/auth/LoginLink";
import { currentPage, loginHref, staffDashboardPath, needsStaffReview } from "@/lib/login-navigation";
import { useStore } from "@/providers/StoreProvider";
export function AuthGate({
  children,
  requiredRole,
  redirectStaff = false,
  redirectGuests = false,
}: {
  children: ReactNode;
  requiredRole?: "ADMIN" | "SHIPPER" | "EMPLOYEE" | "STAFF";
  redirectStaff?: boolean;
  redirectGuests?: boolean;
}) {
  const { user, ready, sessionUnavailable, reloadUser } = useStore();
  const pathname = usePathname();
  const router = useRouter();
  const staffDashboard = redirectStaff || (requiredRole && needsStaffReview(user))
    ? staffDashboardPath(user) : undefined;
  useEffect(() => {
    if (ready && !sessionUnavailable && !user && redirectGuests) router.replace(loginHref(currentPage()));
    if (staffDashboard) router.replace(staffDashboard);
  }, [pathname, ready, redirectGuests, router, sessionUnavailable, staffDashboard, user]);
  if (staffDashboard) return null;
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
        <LoginLink className="primary">
          Đăng nhập / Đăng ký
        </LoginLink>
      </div>
    );
  const allowed = requiredRole === "STAFF" ? user.role === "ADMIN" || user.role === "EMPLOYEE" : user.role === requiredRole;
  if (requiredRole && !allowed)
    return <p className="error">{requiredRole === "SHIPPER" ? "Khu vực dành cho shipper." : "Bạn không có quyền truy cập khu vực này."}</p>;
  return children;
}
