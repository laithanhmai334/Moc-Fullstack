import { approveShipper, MocApi, syntheticAccount, vietnamDate, type Order } from "./support/api";
import { expect, test } from "./support/fixtures";
import { assign, checkout, confirmAndAssign, proofPhoto } from "./support/orders";

test("Admin xác nhận trên màn hình đơn và Shipper giao COD qua giao diện", async ({
  browser,
  baseURL,
  page,
  admin,
  customer,
  catalog,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  const email = process.env.E2E_ADMIN_EMAIL!;
  const password = process.env.E2E_ADMIN_PASSWORD!;
  const staffPage = new MocApi(page.request);
  await staffPage.login({ email, password });
  await page.goto(`/admin/orders/${order.id}`);
  await page.getByRole("button", { name: "Xác nhận đơn", exact: true }).click();
  await expect(
    page.getByRole("button", { name: "Xác nhận đơn", exact: true }),
  ).toHaveCount(0);

  const context = await browser.newContext({
    baseURL,
    locale: "vi-VN",
    timezoneId: "Asia/Ho_Chi_Minh",
  });
  try {
    const courier = new MocApi(context.request);
    const login = syntheticAccount();
    const { id } = await courier.register(login);
    await admin.send(`/admin/delivery/users/${id}/shipper`, {
      method: "PATCH",
    });
    await courier.login(login);
    await approveShipper(courier, admin, id);
    await assign(admin, order.id, id);
    const delivery = await context.newPage();
    await delivery.goto("/shipper");
    await delivery.getByRole("link", { name: `Chi tiết đơn #${order.id}` }).click();
    await expect(delivery).toHaveURL(`/shipper/deliveries/${order.id}`);
    await delivery
      .getByRole("button", { name: "Nhận hàng và bắt đầu giao" })
      .click();
    await delivery
      .getByLabel("Ảnh gói hàng tại nơi bàn giao")
      .setInputFiles(proofPhoto);
    await delivery.getByRole("checkbox", { name: /Tôi đã thu đủ/ }).check();
    await delivery
      .getByRole("button", { name: "Xác nhận đã giao", exact: true })
      .click();
    await expect(
      delivery
        .getByLabel("Tiến độ giao hàng")
        .getByText("Đã giao hàng", { exact: true }),
    ).toBeVisible();
    expect(await customer.api.json<Order>(`/orders/${order.id}`)).toMatchObject(
      {
        status: "DELIVERED",
        payment: { status: "PAID" },
      },
    );
  } finally {
    await context.close();
  }
});

test("Admin thêm ca bổ sung cho shipper đã duyệt", async ({ page, shipper }) => {
  await new MocApi(page.request).login({
    email: process.env.E2E_ADMIN_EMAIL!,
    password: process.env.E2E_ADMIN_PASSWORD!,
  });
  const { user } = await shipper.api.json<{ user: { email: string } }>("/staff/me");
  await page.goto("/admin/staff");
  await page.getByLabel("Tìm nhân sự").fill(user.email);
  await page.getByRole("button", { name: "Xem chi tiết" }).click();
  await page.getByRole("button", { name: "Thêm ca bổ sung" }).click();
  const first = vietnamDate(4);
  await page.getByLabel("Từ ngày").fill(first);
  await page.getByLabel("Đến ngày").fill(vietnamDate(5));
  await page.getByLabel("Lý do", { exact: true }).fill("Thiếu người giao");
  page.once("dialog", (dialog) => void dialog.accept());
  await page.getByRole("button", { name: "Thêm ca", exact: true }).click();
  const row = page.getByRole("row", { name: first.split("-").reverse().join("/") });
  await expect(row).toContainText("Ca bổ sung");
  await expect(row).toContainText("Thiếu người giao");
  const profile = await shipper.api.json<{ shifts: { addedBy?: string | null }[] }>("/staff/me");
  expect(profile.shifts.filter((shift) => shift.addedBy)).toHaveLength(5);
});

test("Giao lại giữ đúng trạng thái shipper đang giữ hàng", async ({ browser, baseURL, page, admin, customer, catalog }) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  const context = await browser.newContext({ baseURL, locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh" });
  try {
    const courier = new MocApi(context.request);
    const login = syntheticAccount();
    const { id } = await courier.register(login);
    await admin.send(`/admin/delivery/users/${id}/shipper`, { method: "PATCH" });
    await courier.login(login);
    await approveShipper(courier, admin, id);
    await confirmAndAssign(admin, order.id, id);
    const path = `/shipper/deliveries/${order.id}`;
    await courier.send(`${path}/start`, { method: "POST" });
    await courier.send(`${path}/failed`, {
      method: "POST",
      data: { kind: "CUSTOMER_UNREACHABLE", reason: "Đã gọi ba lần" },
    });

    await new MocApi(page.request).login({
      email: process.env.E2E_ADMIN_EMAIL!,
      password: process.env.E2E_ADMIN_PASSWORD!,
    });
    await page.goto(`/admin/orders/${order.id}`);
    await page.getByRole("button", { name: "Giao lại với shipper đang giữ hàng" }).click();
    await expect(page.getByLabel("Tiến độ giao hàng").getByText("Chờ giao lại · Shipper giữ hàng")).toBeVisible();

    const delivery = await context.newPage();
    await delivery.goto(path);
    await expect(delivery.getByText("Chờ giao lại · Shipper giữ hàng")).toBeVisible();
    await expect(delivery.getByText("Chờ shipper nhận hàng")).toHaveCount(0);
    await delivery.getByRole("button", { name: "Bắt đầu giao lại" }).click();
    await expect(delivery.getByText("Đang giao hàng", { exact: true })).toBeVisible();
    const { events } = await customer.api.json<{ events: { note: string }[] }>(`/orders/${order.id}/delivery`);
    expect(events.map((event) => event.note)).toEqual(
      expect.arrayContaining(["Giao lại với shipper đang giữ hàng", "Bắt đầu giao lại"]),
    );
  } finally {
    await context.close();
  }
});

test("Shipper xác nhận trả hàng về kho khi đơn đã hủy", async ({ browser, baseURL, page, admin, customer, catalog }) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  const context = await browser.newContext({ baseURL, locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh" });
  try {
    const courier = new MocApi(context.request);
    const login = syntheticAccount();
    const { id } = await courier.register(login);
    await admin.send(`/admin/delivery/users/${id}/shipper`, { method: "PATCH" });
    await courier.login(login);
    await approveShipper(courier, admin, id);
    await confirmAndAssign(admin, order.id, id);
    const path = `/shipper/deliveries/${order.id}`;
    await courier.send(`${path}/start`, { method: "POST" });
    await admin.send(`/admin/orders/${order.id}/cancel`, { method: "POST", data: { note: "Kiểm thử" } });

    const delivery = await context.newPage();
    await delivery.goto(path);
    await expect(delivery.getByText("Đã hủy đơn · Cần trả hàng về kho")).toBeVisible();
    await delivery.getByLabel("Thao tác với kiện hàng").selectOption("RETURNED");
    await delivery.getByRole("button", { name: "Tôi đã trả hàng cho kho" }).click();
    await expect(delivery.getByText("Đã hủy đơn · Chờ kho kiểm nhận")).toBeVisible();
    await expect(delivery.getByLabel("Thao tác với kiện hàng")).toHaveCount(0);

    await new MocApi(page.request).login({
      email: process.env.E2E_ADMIN_EMAIL!,
      password: process.env.E2E_ADMIN_PASSWORD!,
    });
    await page.goto(`/admin/orders/${order.id}`);
    await expect(page.getByText("Đã hủy đơn · Chờ kho kiểm nhận")).toBeVisible();
    await page.getByText(/Nhật ký kiện hàng/).click();
    await expect(page.getByText("Tôi đã trả hàng cho kho")).toBeVisible();
    await admin.send(`/admin/orders/${order.id}/stock-return`, { method: "POST", data: { resellable: true } });
    await delivery.reload();
    await expect(delivery.getByText("Đã hủy đơn", { exact: true })).toBeVisible();
  } finally {
    await context.close();
  }
});
