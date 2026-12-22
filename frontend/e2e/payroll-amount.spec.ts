import { expect, test } from "@playwright/test";

test("Nhập lương theo nhóm nghìn, đọc thành chữ và lưu số đồng nguyên", async ({ page }) => {
  let role = "ADMIN";
  let saved: unknown;
  const row = {
    shipperId: 42, shipperName: "Shipper mẫu", deliveryCount: 0,
    basePay: 0, perDeliveryPay: 0, totalPay: 0, revision: 0,
  };
  await page.route("**/api/**", route => {
    const request = route.request();
    const { pathname, searchParams } = new URL(request.url());
    const payroll = { ...row, month: searchParams.get("month") };
    if (pathname === "/api/auth/me") {
      return route.fulfill({ json: { id: 42, name: "Mẫu", role, eligible: true } });
    }
    if (pathname === "/api/auth/csrf") return route.fulfill({ json: { token: "test" } });
    if (pathname === "/api/notifications") return route.fulfill({ json: { items: [], unread: 0 } });
    if (pathname === "/api/admin/shipper-payroll") return route.fulfill({ json: [
      { ...payroll, role: "SHIPPER" },
      { ...payroll, role: "EMPLOYEE", shipperId: 43, shipperName: "Nhân viên mẫu", basePay: 12500000, perDeliveryPay: 0, totalPay: 12500000, revision: 1 },
    ] });
    if (pathname === "/api/admin/shipper-payroll/42" && request.method() === "PUT") {
      saved = request.postDataJSON();
      Object.assign(row, saved, { revision: 1, qualityBonus: 15000, totalPay: 12515000 });
      return route.fulfill({ json: { ...payroll, ...row } });
    }
    if (pathname === "/api/staff/me/payroll") return route.fulfill({ json: { ...payroll, role } });
    return route.fulfill({ json: [] });
  });

  await page.goto("/admin/shipper-payroll");
  await page.getByRole("row").filter({ hasText: "Shipper mẫu" }).getByRole("button").click();
  const base = page.getByLabel("Lương cơ bản (đồng)");
  const rate = page.getByLabel("Tiền mỗi đơn giao thành công (đồng)");
  const bonus = page.getByLabel("Tiền khen thưởng (đồng)");
  await expect(bonus).toHaveAccessibleDescription("Không đồng");
  await base.fill("");
  await base.pressSequentially("12500000");
  await expect(base).toHaveValue("12.500.000");
  await expect(base).toHaveAccessibleDescription("Mười hai triệu năm trăm nghìn đồng");
  await base.press("Home");
  await base.press("ArrowRight");
  await base.press("ArrowRight");
  await base.press("Delete");
  await expect(base).toHaveValue("1.200.000");
  await base.press("5");
  await expect(base).toHaveValue("12.500.000");
  await rate.fill("10000001");
  await expect(rate).toHaveAccessibleDescription("Tối đa 10.000.000 đồng.");
  await page.getByRole("button", { name: "Lưu bảng lương" }).click();
  await expect(rate).toBeFocused();
  expect(saved).toBeUndefined();
  await rate.fill("21005");
  await expect(rate).toHaveAccessibleDescription("Hai mươi mốt nghìn không trăm lẻ năm đồng");
  await bonus.fill("1.000.000.000");
  await expect(bonus).toHaveAccessibleDescription("Một tỷ đồng");
  await bonus.fill("15000");
  await expect(bonus).toHaveAccessibleDescription("Mười lăm nghìn đồng");
  await page.getByRole("button", { name: "Lưu bảng lương" }).click();
  await expect(page.getByText("Đã lưu bảng lương.")).toBeVisible();
  expect(saved).toEqual({ basePay: 12500000, perDeliveryPay: 21005, qualityBudget: 15000, revision: 0 });

  await page.setViewportSize({ width: 390, height: 844 });
  await page.getByRole("row").filter({ hasText: "Nhân viên mẫu" }).getByRole("button").click();
  await expect(rate).toHaveCount(0);
  await expect(base).toHaveValue("12.500.000");
  await bonus.fill("999999999");
  await expect(bonus).toHaveValue("999.999.999");
  await expect(bonus).toHaveAccessibleDescription(/Chín trăm chín mươi chín triệu.*đồng/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

  await page.setViewportSize({ width: 1280, height: 800 });
  role = "SHIPPER";
  await page.goto("/shipper/payroll");
  await expect(page.getByRole("columnheader", { name: "Tiền khen thưởng" })).toBeVisible();
  await expect(page.getByText("Trước khi giảm", { exact: false })).toBeVisible();
});
