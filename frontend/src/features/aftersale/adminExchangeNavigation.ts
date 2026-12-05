export function adminExchangeListHref(status?: string | string[] | null, page?: string | string[] | null) {
  const query = new URLSearchParams({ tab: "exchanges" });
  if (typeof status === "string" && status) query.set("status", status);
  if (typeof page === "string" && Number(page) > 0) query.set("page", page);
  return "/admin?" + query.toString();
}
