import type { User } from "@/types";

export function needsStaffReview(user?: User | null) {
  return (user?.role === "EMPLOYEE" || user?.role === "SHIPPER") && user.eligible !== true;
}

export function staffDashboardPath(user?: User | null) {
  if (needsStaffReview(user)) return "/staff";
  const role = user?.role;
  if (role === "ADMIN" || role === "EMPLOYEE") return "/admin";
  if (role === "SHIPPER") return "/shipper";
}

export function isStaffPage(path: string) {
  return /^\/(?:admin|shipper|staff)(?:[/?#]|$)/.test(path);
}

export function loginHref(returnTo: string, register = false) {
  const query = new URLSearchParams({ next: returnTo });
  if (register) query.set("mode", "register");
  return `/login?${query}`;
}

export function currentPage() {
  const { pathname, search, hash } = window.location;
  return pathname + search + hash;
}

export function loginReturnTo(value: string | string[] | undefined) {
  if (typeof value !== "string" || !/^\/(?![\\/])/.test(value)) return;

  const base = "https://moc.invalid";
  try {
    const { origin, pathname, search, hash } = new URL(value, base);
    if (origin !== base || pathname.startsWith("//") || /^\/(?:api|login|reset-password)(?:\/|$)/.test(pathname)) return;
    return pathname + search + hash;
  } catch {
    return;
  }
}
