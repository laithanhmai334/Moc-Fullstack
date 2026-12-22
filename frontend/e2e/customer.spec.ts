import { randomUUID } from "node:crypto";
import {
  MocApi,
  shipping,
  syntheticAccount,
  type Order,
  type Product,
} from "./support/api";
import { expect, test } from "./support/fixtures";
import { checkout, orderStatus } from "./support/orders";

test("Đăng ký qua trình duyệt, đăng xuất và đăng nhập lại", async ({
  page,
}) => {
  const account = syntheticAccount();
  await page.goto("/login");
  await page.getByRole("button", { name: "Đăng ký", exact: true }).click();
  await page.getByLabel("Họ tên").fill(account.name);
  await page.getByLabel("Email").fill(account.email);
  await page.getByLabel("Mật khẩu").fill(account.password);
  await page.getByRole("button", { name: "Đăng ký", exact: true }).click();
  await expect
    .poll(async () => (await page.request.get("/api/auth/me")).status())
    .toBe(200);
  const api = new MocApi(page.request);
  await api.send("/auth/logout", { method: "POST" }, 204);
  await api.send("/auth/me", {}, 401);
  await page.goto("/login");
  await page.getByLabel("Email").fill(account.email);
  await page.getByLabel("Mật khẩu").fill(account.password);
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect
    .poll(async () => (await page.request.get("/api/auth/me")).status())
    .toBe(200);
});

test("Lưu địa chỉ, hồ sơ da và lọc gợi ý theo thành phần cần tránh", async ({
  customer,
  catalog,
}) => {
  const { api } = customer;
  await api.send("/checkout/shipping", {}, 204);
  await api.send("/checkout/shipping", { method: "PUT", data: shipping }, 204);
  expect(await api.json("/checkout/shipping")).toMatchObject(shipping);

  const item = await api.json<Product & { skins: string }>(
    `/products/${catalog.product.id}`,
  );
  const preferences = {
    skin: item.skins,
    budget: item.price,
    avoid: "Glycerin",
    categoryId: catalog.category.id,
  };
  await api.send("/profile", { method: "PUT", data: preferences });
  expect(await api.json("/profile")).toMatchObject(preferences);
  const results = await api.json<{ product: Product }[]>("/recommendations");
  expect(results.every(({ product }) => product.price <= item.price)).toBe(
    true,
  );
  expect(results.map(({ product }) => product.id)).not.toContain(item.id);
});

test("Yêu cầu khôi phục mật khẩu cho tài khoản không tồn tại", async ({
  actor,
}) => {
  const api = await actor();
  const { enabled } = await api.json<{ enabled: boolean }>(
    "/auth/password-reset",
  );
  await api.send(
    "/auth/password-reset",
    { method: "POST", data: { email: syntheticAccount().email } },
    enabled ? 204 : 503,
  );
});

test("Báo giá thay đổi, đặt lại cùng khóa, hủy và trả tồn kho", async ({
  customer,
  catalog,
  actor,
}) => {
  const { api } = customer;
  const { id, stock } = await api.json<Product>(
    `/products/${catalog.product.id}`,
  );
  await api.send(
    "/orders",
    {
      method: "POST",
      data: {
        ...shipping,
        items: [{ productId: id, quantity: 1 }],
        paymentMethod: "COD",
        expectedTotal: 1,
        requestKey: randomUUID(),
      },
    },
    409,
  );
  const { order, retry } = await checkout(api, id);
  expect((await retry()).id).toBe(order.id);
  expect((await api.json<Product>(`/products/${id}`)).stock).toBe(stock - 1);
  expect(await api.json<Order[]>(`/orders?orderId=${order.id}`)).toEqual([
    expect.objectContaining({ id: order.id }),
  ]);
  const other = await actor();
  await other.register();
  await other.send(`/orders/${order.id}`, {}, 404);
  const cancelled = await api.json<Order>(`/orders/${order.id}/cancel`, {
    method: "POST",
  });
  expect(cancelled.status).toBe("CANCELLED");
  expect((await api.json<Product>(`/products/${id}`)).stock).toBe(stock);
});

test("Đơn đã xác nhận khóa tự hủy và chưa giao thì chưa được đánh giá", async ({
  admin,
  customer,
  catalog,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  await orderStatus(admin, order.id, "CONFIRMED");
  await customer.api.send(
    `/orders/${order.id}/cancel`,
    { method: "POST" },
    400,
  );
  await customer.api.send(
    `/orders/${order.id}/reviews`,
    {
      method: "POST",
      data: {
        productId: catalog.product.id,
        rating: 5,
        content: "Đánh giá kiểm thử",
      },
    },
    400,
  );
});
