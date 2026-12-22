import { approveShipper, MocApi, syntheticAccount, type Order } from "./support/api";
import { expect, test } from "./support/fixtures";
import { assign, checkout, proofPhoto } from "./support/orders";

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
