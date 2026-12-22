import { expect, test } from "@playwright/test";

for (const [role, path, width] of [
  ["EMPLOYEE", "/staff/payroll", 375],
  ["SHIPPER", "/shipper/payroll", 1280],
] as const) {
  test(`${role} opens the paid month from the bell`, async ({ page }) => {
    await page.setViewportSize({ width, height: 850 });
    const month = "2024-05";
    const createdAt = "2024-06-02T01:00:00Z";
    let read = false;
    await page.route("**/api/**", route => {
      const { pathname, searchParams } = new URL(route.request().url());
      const reply = (json: unknown) => route.fulfill({ json });
      if (pathname === "/api/auth/me") return reply({ id: 7, role, name: "Kiểm thử", eligible: true });
      if (pathname === "/api/auth/csrf") return reply({ token: "fixture" });
      if (pathname === "/api/auth/session-status" || pathname === "/api/auth/activity") {
        const expires = new Date(Date.now() + 3600000).toISOString();
        return reply({ sessionRef: "payroll", serverTime: new Date().toISOString(),
          idleExpiresAt: expires, absoluteExpiresAt: expires });
      }
      if (pathname === "/api/notifications/9/read" && route.request().method() === "POST") {
        read = true;
        return route.fulfill({ status: 204 });
      }
      if (pathname === "/api/notifications") {
        const payroll = read ? 0 : 1;
        return reply({ unread: 3 + payroll, unreadByCategory: { ORDER: 3, REVIEW: 0, PAYROLL: payroll },
          items: searchParams.get("category") === "PAYROLL" ? [{
            id: 9, category: "PAYROLL", kind: "PAYROLL_PAID", orderId: null, payrollMonth: month, createdAt, read,
          }] : [] });
      }
      if (pathname === "/api/staff/me/payroll") {
        const period = searchParams.get("month");
        return reply({ shipperId: 7, role, month: period, deliveryCount: 0, basePay: 1000000,
          perDeliveryPay: 0, totalPay: 1000000, revision: 2, paidAt: period === month ? createdAt : null });
      }
      return route.fulfill({ status: 404, json: {} });
    });

    await page.goto(path);
    const profile = page.getByRole("link", { name: "Hồ sơ & ca làm" });
    await expect(profile).toHaveCSS("align-items", "center");
    await expect(profile).toHaveCSS("justify-content", "center");
    await page.getByRole("button", { name: "Thông báo, 4 chưa đọc" }).click();
    await page.getByRole("button", { name: "Lương, 1 chưa đọc" }).click();
    const link = page.getByRole("link", { name: /Đã trả lương tháng 05\/2024/ });
    await expect(link).not.toContainText("Đơn #");
    await link.click();
    await expect(page).toHaveURL(new RegExp(path + "\\?month=" + month + "$"));
    await expect(page.locator('input[type="month"]')).toHaveValue(month);
    await expect(page.getByText(/Đã trả ·/)).toBeVisible();
    await expect(page.getByRole("button", { name: "Thông báo, 3 chưa đọc" })).toBeVisible();
    expect(read).toBe(true);
  });
}
