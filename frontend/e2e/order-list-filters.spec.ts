import { expect, test } from "@playwright/test";

for (const [role, endpoint] of [
  ["CUSTOMER", "/api/orders"],
  ["GUEST", "/api/guest/orders"],
  ["ADMIN", "/api/admin/orders"],
] as const) {
  test(`${role} filters and sorts only its own order feed across pages`, async ({ page }) => {
    const admin = role === "ADMIN";
    if (role === "GUEST") await page.setViewportSize({ width: 375, height: 812 });
    const rows = Array.from({ length: 101 }, (_, index) => ({
      id: 101 - index, total: (101 - index) * 1000, status: "DELIVERED",
      createdAt: "2026-12-11T17:00:00Z",
      items: [{ productId: 1, productName: "Kem dưỡng", unitPrice: 1000, quantity: 1 }],
    }));
    const requests: URL[] = [];
    await page.route("**/api/**", route => {
      const url = new URL(route.request().url());
      if (url.pathname === "/api/auth/me") {
        return route.fulfill(role === "GUEST" ? { status: 401, json: {} }
          : { json: { id: 1, name: "Kiểm thử", role } });
      }
      if (url.pathname.endsWith("/orders")) {
        requests.push(url);
        const before = Number(url.searchParams.get("before") ?? 102);
        return route.fulfill({ json: rows.filter(row => row.id < before).slice(0, Number(url.searchParams.get("limit"))) });
      }
      if (url.pathname.endsWith("/notifications")) {
        return route.fulfill({ json: { items: [], unreadCount: 0 } });
      }
      if (url.pathname === "/api/auth/csrf") return route.fulfill({ json: { token: "fixture" } });
      if (url.pathname === "/api/auth/session-status" || url.pathname === "/api/auth/activity") {
        const expires = new Date(Date.now() + 3_600_000).toISOString();
        return route.fulfill({ json: {
          sessionRef: "order-test", serverTime: new Date().toISOString(),
          idleExpiresAt: expires, absoluteExpiresAt: expires,
        } });
      }
      return route.fulfill({ status: 404, json: {} });
    });

    await page.goto(admin ? "/admin?tab=orders" : "/orders");
    const ids = page.locator(".dashboard-order-id a");
    await expect(ids.first()).toHaveText("#101");
    if (admin) await page.getByLabel("Chỉ đơn cần xử lý").check();
    const summary = page.locator("summary").filter({ hasText: "Bộ lọc nâng cao cho đơn hàng" });
    await summary.press("Enter");
    const form = page.getByRole("form", { name: "Bộ lọc nâng cao cho đơn hàng" });
    const field = form.getByLabel("Trường");
    await expect(field.locator("option", { hasText: "Đối soát COD" })).toHaveCount(admin ? 1 : 0);
    await field.selectOption({ label: "Mã đơn" });
    await form.getByLabel("Toán tử").selectOption("lte");
    await form.getByRole("spinbutton", { name: "Giá trị" }).fill("2");
    await form.getByRole("button", { name: "Áp dụng bộ lọc" }).click();
    await expect(ids).toHaveText(["#2", "#1"]);

    await page.locator("summary").filter({ hasText: "Sắp xếp cho đơn hàng" }).click();
    const sort = page.getByRole("form", { name: "Sắp xếp cho đơn hàng" });
    await sort.getByLabel("Trường").selectOption({ label: "Tổng tiền" });
    await sort.getByRole("button", { name: "Áp dụng sắp xếp" }).click();
    await expect(ids).toHaveText(["#1", "#2"]);
    expect(requests.every(url => url.pathname === endpoint)).toBe(true);
    expect(requests.at(-1)?.searchParams.get("issues")).toBe(admin ? "true" : null);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  });
}
