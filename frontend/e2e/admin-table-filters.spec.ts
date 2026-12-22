import { expect, test } from "@playwright/test";
import {
  compileTableFilter,
  compileTableSort,
  type FilterCondition,
  type FilterField,
} from "../src/features/admin/table-filter";

test("advanced logic uses condition numbers and compares dates in Vietnam", () => {
  type Row = { name?: string; stock: number; receivedAt?: string };
  const fields: FilterField<Row>[] = [
    ["Tên", "text", row => row.name],
    ["Tồn", "number", row => row.stock],
    ["Ngày nhận", "date", row => row.receivedAt],
  ];
  const conditions: FilterCondition[] = [
    { id: 0, field: "0", operator: "contains", value: "MỘC" },
    { id: 4, field: "1", operator: "gte", value: "0" },
    { id: 8, field: "2", operator: "eq", value: "2026-12-13" },
  ];
  const matches = compileTableFilter(fields, conditions, "1 AND (2 OR NOT 3)");
  expect(matches({ name: "mộc", stock: 0 })).toBe(true);
  expect(matches({ name: "mộc", stock: -1, receivedAt: "2026-12-12T19:00:00Z" })).toBe(false);
  expect(matches({ stock: 100 })).toBe(false);
  expect(compileTableFilter(fields, conditions, "")({ name: "mộc", stock: 0 })).toBe(false);
  expect(() => compileTableFilter(fields, conditions, "1 OR (4 AND 2)")).toThrow(/Logic không hợp lệ/);
});

test("date ranges include both Vietnam calendar days and reject reversed or invalid dates", () => {
  const fields: FilterField<{ date?: string }>[] = [["Ngày", "date", row => row.date]];
  const condition = { id: 0, field: "0", operator: "between", value: "2026-12-12", endValue: "2026-12-13" };
  const matches = compileTableFilter(fields, [condition], "");
  expect(matches({ date: "2026-12-11T17:00:00Z" })).toBe(true);
  expect(matches({ date: "2026-12-13T16:59:59Z" })).toBe(true);
  expect(matches({ date: "2026-12-13T17:00:00Z" })).toBe(false);
  expect(matches({ date: "2026-12-11T16:59:59Z" })).toBe(false);
  expect(matches({})).toBe(false);
  expect(() => compileTableFilter(fields, [{ ...condition, endValue: "2026-12-11" }], "")).toThrow(/Từ ngày/);
  expect(() => compileTableFilter(fields, [{ ...condition, endValue: "2026-12-32" }], "")).toThrow(/Chọn đủ ngày/);
});

test("sorting respects numeric, date and text priorities with blanks last", () => {
  type Row = { name: string; count?: number; date: string };
  const fields: FilterField<Row>[] = [
    ["Tên", "text", row => row.name],
    ["Số đơn", "number", row => row.count],
    ["Ngày", "date", row => row.date],
  ];
  const rows = [
    { name: "Mộc 10", count: 10, date: "2026-12-13" },
    { name: "Chưa có số đơn", date: "2026-12-13" },
    { name: "Mộc 2", count: 10, date: "2026-12-13T01:00:00+07:00" },
    { name: "Mộc 3", count: 2, date: "2026-12-12" },
    { name: "Mộc 1", count: 10, date: "2026-12-13T01:00:00+07:00" },
  ];
  const sort = compileTableSort(fields, [
    { field: "1", direction: "desc" }, { field: "2", direction: "desc" }, { field: "0", direction: "asc" },
  ]);
  expect(sort(rows).map(row => row.name)).toEqual(["Mộc 1", "Mộc 2", "Mộc 10", "Mộc 3", "Chưa có số đơn"]);
  expect(rows[0].name).toBe("Mộc 10");
});

test("customer date filters and sort priorities work across API pages", async ({ page }) => {
  await page.route("**/api/auth/me", route => route.fulfill({
    json: { id: 1, name: "Quản trị kiểm thử", email: "admin@example.test", role: "ADMIN" },
  }));
  await page.route("**/api/auth/csrf", route => route.fulfill({ json: { token: "fixture" } }));
  await page.route(/\/api\/auth\/(session-status|activity)$/, route => {
    const now = new Date();
    const expires = new Date(now.getTime() + 3_600_000).toISOString();
    return route.fulfill({ json: {
      sessionRef: "filter-test",
      serverTime: now.toISOString(),
      lastActivityAt: now.toISOString(),
      idleExpiresAt: expires,
      absoluteExpiresAt: expires,
    } });
  });
  const rows = Array.from({ length: 25 }, (_, index) => ({
    id: index + 1,
    name: `Khách kiểm thử ${index + 1}`,
    email: `guest${index + 1}@example.test`,
    enabled: true,
    orderCount: index === 1 ? 8 : 0,
    lastOrderAt: index === 1 ? "2026-12-11T17:00:00Z" : null,
  }));
  const target = {
    id: 26, name: "Khách ở trang sau", email: "target@example.test", enabled: true, orderCount: 8,
    lastOrderAt: "2026-12-13T16:59:59Z",
  };
  await page.route(url => url.pathname === "/api/admin/customers", route => route.fulfill({
    json: new URL(route.request().url()).searchParams.get("page") === "1" ? [target] : [...rows, target],
  }));
  await page.goto("/admin?tab=customers");
  await expect(page.getByRole("rowheader", { name: "Khách kiểm thử 1 guest1@example.test" })).toBeVisible();
  await expect(page.getByRole("rowheader", { name: /Khách ở trang sau/ })).toHaveCount(0);
  await page.locator("summary").filter({ hasText: "Bộ lọc nâng cao cho khách hàng" }).click();
  const form = page.getByRole("form", { name: "Bộ lọc nâng cao cho khách hàng" });
  const first = form.getByRole("group", { name: "Điều kiện 1" });
  await first.getByLabel("Trường").selectOption({ label: "Số đơn" });
  await first.getByLabel("Toán tử").selectOption("gte");
  await first.getByRole("spinbutton", { name: "Giá trị" }).fill("5");
  await form.getByRole("button", { name: "Thêm điều kiện" }).click();
  const second = form.getByRole("group", { name: "Điều kiện 2" });
  await second.getByLabel("Trường").selectOption({ label: "Email" });
  await second.getByRole("textbox", { name: "Giá trị" }).fill("target");
  await form.getByLabel("Logic kết hợp").fill("1 AND (2 OR 3)");
  await form.getByRole("button", { name: "Áp dụng bộ lọc" }).click();
  await expect(form.getByRole("alert")).toHaveText(/Logic không hợp lệ/);
  await form.getByLabel("Logic kết hợp").fill("1 AND 2");
  await form.getByRole("button", { name: "Áp dụng bộ lọc" }).click();
  await expect(page.getByText("1 kết quả phù hợp.")).toBeVisible();
  await expect(page.getByRole("rowheader", { name: /Khách ở trang sau/ })).toBeVisible();
  await expect(page.getByRole("rowheader", { name: /Khách kiểm thử/ })).toHaveCount(0);
  await form.getByRole("button", { name: "Xóa bộ lọc" }).click();
  await expect(page.getByRole("rowheader", { name: /Khách kiểm thử/ })).toHaveCount(25);

  await page.locator("summary").filter({ hasText: "Sắp xếp cho khách hàng" }).click();
  const sorting = page.getByRole("form", { name: "Sắp xếp cho khách hàng" });
  const primary = sorting.getByRole("group", { name: "Ưu tiên 1" });
  await primary.getByRole("combobox", { name: "Trường" }).selectOption({ label: "Số đơn" });
  await primary.getByRole("combobox", { name: "Thứ tự" }).selectOption("desc");
  await sorting.getByRole("button", { name: "Thêm trường sắp xếp" }).click();
  const secondary = sorting.getByRole("group", { name: "Ưu tiên 2" });
  await secondary.getByRole("combobox", { name: "Trường" }).selectOption({ label: "Email" });
  await sorting.getByRole("button", { name: "Áp dụng sắp xếp" }).click();
  const displayed = page.getByRole("region", { name: "Khách hàng", exact: true }).getByRole("rowheader");
  await expect(displayed.nth(0)).toContainText("Khách kiểm thử 2");
  await expect(displayed.nth(1)).toContainText("Khách ở trang sau");

  await secondary.getByRole("button", { name: "Tăng ưu tiên cho dòng 2" }).click();
  await sorting.getByRole("button", { name: "Áp dụng sắp xếp" }).click();
  await expect(displayed.nth(0)).toContainText("Khách kiểm thử 1");
  await expect(displayed.filter({ hasText: "Khách ở trang sau" })).toHaveCount(0);

  await first.getByRole("combobox", { name: "Trường" }).selectOption({ label: "Ngày đặt đơn gần nhất" });
  await first.getByRole("combobox", { name: "Toán tử" }).selectOption({ label: "Trong khoảng" });
  await first.getByLabel("Từ ngày", { exact: true }).fill("2026-12-12");
  await first.getByLabel("Đến ngày", { exact: true }).fill("2026-12-11");
  await form.getByRole("button", { name: "Áp dụng bộ lọc" }).click();
  await expect(form.getByRole("alert")).toHaveText(/Từ ngày phải trước hoặc trùng/);
  await first.getByLabel("Đến ngày", { exact: true }).fill("2026-12-13");
  await form.getByRole("button", { name: "Áp dụng bộ lọc" }).click();
  await expect(page.getByText("2 kết quả phù hợp.")).toBeVisible();
  await expect(displayed).toHaveCount(2);
  await expect(displayed.nth(1)).toContainText("Khách ở trang sau");
  await sorting.getByRole("button", { name: "Xóa sắp xếp" }).click();
  await expect(page.getByText("2 kết quả phù hợp.")).toBeVisible();
});
