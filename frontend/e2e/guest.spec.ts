import { MocApi, shipping } from "./support/api";
import { expect, test } from "./support/fixtures";
import { checkout, completeViaAdmin } from "./support/orders";

test("Khách vãng lai đặt COD từ giỏ hàng và tự hủy", async ({
  page,
  catalog,
}) => {
  await page.goto(`/products/${catalog.product.id}`);
  await expect(
    page.getByRole("heading", { name: catalog.product.name }),
  ).toBeVisible();
  await page
    .getByRole("button", { name: "Thêm vào giỏ hàng", exact: true })
    .click();
  await page.getByRole("link", { name: "Giỏ hàng, 1 sản phẩm" }).click();
  await expect(
    page.getByRole("heading", { name: catalog.product.name }),
  ).toBeVisible();
  await page.getByLabel("Người nhận").fill(shipping.recipient);
  await page.getByLabel("Số điện thoại").fill(shipping.phone);
  await page.getByLabel("Địa chỉ").fill(shipping.address);
  await page.getByLabel("Khu vực giao").selectOption("HCM");
  await page.getByRole("button", { name: "Xác nhận đặt hàng" }).click();
  await expect(page).toHaveURL(/\/guest-order\/\d+/);
  await expect(page.getByText("Đã đặt hàng.", { exact: true })).toBeVisible();
  page.once("dialog", (dialog) => dialog.accept());
  await page.getByRole("button", { name: "Hủy đơn hàng", exact: true }).click();
  await expect(
    page.getByRole("status").filter({ hasText: "Đơn hàng đã hủy." }),
  ).toBeVisible();
});

test("Đơn khách dùng cookie riêng và chuyển quyền sang tài khoản sau khi liên kết", async ({
  admin,
  actor,
  catalog,
  page,
}) => {
  const guest = new MocApi(page.request);
  const other = await actor();
  const { order, retry } = await checkout(guest, catalog.product.id, {
    guest: true,
  });
  expect((await retry()).id).toBe(order.id);
  await other.send(`/guest/orders/${order.id}`, {}, 404);
  await guest.send(`/guest/orders/${order.id}/claim`, { method: "POST" }, 401);
  await completeViaAdmin(admin, order.id);
  await guest.send(`/orders/${order.id}/after-sale`, {}, 401);
  await guest.send(`/orders/${order.id}/exchanges`, {}, 401);

  await guest.register();
  await page.goto(`/guest-order/${order.id}`);
  await page.getByRole("button", { name: "Thêm vào lịch sử mua hàng" }).click();
  await expect(page).toHaveURL(new RegExp(`/orders/${order.id}$`));
  await guest.send(`/guest/orders/${order.id}`, {}, 404);
  await guest.send(`/orders/${order.id}/after-sale`);
  await guest.send(`/orders/${order.id}/exchanges`);
  await expect(
    page.getByRole("heading", { name: `Đơn #${order.id}` }),
  ).toBeVisible();
  await expect(
    page.getByRole("heading", { name: "Sản phẩm trong đơn" }),
  ).toBeVisible();
});
