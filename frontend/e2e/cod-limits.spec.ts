import { expect, test, type Page } from "@playwright/test";

const defaults = {
  limitHours: 24, limitAmount: 5000000, remindHours: 12, warnHours: 20,
  warnAmount: 3000000, escalateHours: 48, reviewHours: 4, discrepancyHours: 24,
};

async function fixture(page: Page, role: "ADMIN" | "SHIPPER") {
  const shipper = { id: 7, name: "Shipper thử nghiệm", role: "SHIPPER", email: "s@example.test" };
  const state = {
    shipperId: shipper.id, name: shipper.name, custom: false, policy: defaults, balance: 5000000,
    awaiting: 2000000, oldestMinutes: 610, orderId: 123, amountBlocked: true, timeBlocked: false,
  };
  await page.route("**/api/**", route => {
    const request = route.request();
    const { pathname, searchParams } = new URL(request.url());
    const reply = (json: unknown) => route.fulfill({ json });
    if (pathname === "/api/auth/me") return reply({ ...shipper, role, eligible: true });
    if (pathname === "/api/auth/csrf") return reply({ token: "fixture" });
    if (pathname === "/api/auth/session-status" || pathname === "/api/auth/activity") {
      const expires = new Date(Date.now() + 3600000).toISOString();
      return reply({ sessionRef: "test", serverTime: new Date().toISOString(),
        idleExpiresAt: expires, absoluteExpiresAt: expires });
    }
    if (pathname === "/api/notifications") return reply({ unread: 0, items: [] });
    if (pathname === "/api/admin/delivery/users") return reply([shipper]);
    if (pathname === "/api/admin/cod-limits") {
      if (request.method() === "PUT") {
        expect(searchParams.get("shipperId")).toBe("7");
        expect(request.postDataJSON()).toEqual({ ...defaults, limitAmount: 6500000 });
        state.custom = true;
        state.policy = request.postDataJSON();
        state.amountBlocked = false;
      }
      return reply({ defaults, shippers: [state] });
    }
    if (pathname === "/api/shipper/cod-limits") return reply(state);
    if (pathname === "/api/shipper/deliveries") return reply([]);
    if (pathname === "/api/orders/9/delivery") return reply({
      orderId: 9, status: "ASSIGNED", paymentMethod: "COD", paymentStatus: "PENDING",
      total: 350000, orderStatus: "CONFIRMED", recipient: "Kiểm thử", phone: "0900000000",
      address: "Địa chỉ kiểm thử", items: [],
    });
    return route.fulfill({ status: 404, json: {} });
  });
}

for (const width of [390, 1280]) {
  test("Admin saves a shipper COD limit at " + width, async ({ page }) => {
    await page.setViewportSize({ width, height: 850 });
    await fixture(page, "ADMIN");
    await page.goto("/admin/deliveries");
    await page.getByText("Cấu hình hạn mức và cảnh báo").click();
    await page.getByLabel("Áp dụng cho").selectOption("7");
    await page.getByLabel("Hạn mức COD (đồng)").fill("6500000");
    await page.getByRole("button", { name: "Lưu mức riêng" }).click();
    await expect(page.getByText(/Đã lưu. Hạn mức mới/)).toBeVisible();
    await expect(page.getByRole("button", { name: "Dùng lại mức chung" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  });

  test("Shipper sees blocked pickup and outstanding COD at " + width, async ({ page }) => {
    await page.setViewportSize({ width, height: 850 });
    await fixture(page, "SHIPPER");
    await page.goto("/shipper");
    await expect(page.getByText(/Đạt hạn mức tiền/)).toBeVisible();
    await expect(page.getByRole("link", { name: /Đơn #123/ })).toHaveAttribute("href", "/shipper/deliveries/123");
    await page.goto("/shipper/deliveries/9");
    await expect(page.getByRole("button", { name: "Nhận hàng và bắt đầu giao" })).toBeDisabled();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  });
}
