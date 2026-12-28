import { randomUUID } from "node:crypto";
import {
  syntheticAccount,
  vietnamDate,
  type Option,
  type Product,
} from "./support/api";
import { expect, test } from "./support/fixtures";

test("Admin nhập kho đúng nhà cung cấp, thử lại phiếu và xem báo cáo", async ({
  admin,
  customer,
  catalog,
}) => {
  await customer.api.send("/admin/products", {}, 403);
  const endpoint = `/products/${catalog.product.id}`;
  const { stock } = await admin.json<Product>(endpoint);
  const input = {
    requestKey: randomUUID(),
    supplierId: catalog.supplier.id,
    items: [
      {
        productId: catalog.product.id,
        quantity: 3,
        code: "E2E-LOT",
        made: vietnamDate(-30),
        expiry: vietnamDate(365),
      },
    ],
  };
  type Receipt = { summary: { id: number }; items: { quantity: number }[] };
  const create = () =>
    admin.json<Receipt>("/admin/stock-receipts", {
      method: "POST",
      data: input,
    });
  const receipt = await create();
  expect((await create()).summary.id).toBe(receipt.summary.id);
  expect(
    await admin.json<Receipt>(`/admin/stock-receipts/${receipt.summary.id}`),
  ).toMatchObject({ items: [{ quantity: 3, code: "E2E-LOT" }] });
  expect((await admin.json<Product>(endpoint)).stock).toBe(stock + 3);
  const day = vietnamDate();
  expect(
    await admin.json(`/admin/reports?from=${day}&to=${day}`),
  ).toMatchObject({
    orders: expect.any(Array),
    dailySales: expect.any(Array),
    lowStock: expect.any(Array),
  });
});

test("Admin khóa rồi mở khách hàng và phiên cũ bị thu hồi", async ({
  admin,
  actor,
}) => {
  const api = await actor();
  const credentials = syntheticAccount();
  const { id } = await api.register(credentials);
  const setAccess = (enabled: boolean) =>
    admin.send(
      `/admin/customers/${id}`,
      { method: "PATCH", data: { enabled } },
      204,
    );
  await setAccess(false);
  await api.send("/auth/me", {}, 401);
  expect(
    await admin.json(
      `/admin/customers?q=${encodeURIComponent(credentials.email)}`,
    ),
  ).toContainEqual(expect.objectContaining({ id, enabled: false }));
  await setAccess(true);
  expect((await api.login(credentials)).id).toBe(id);
});

test("Admin thêm, lưu trữ và khôi phục tùy chọn danh mục", async ({
  admin,
}) => {
  for (const kind of ["categories", "skin-types"]) {
    const name = `E2E ${randomUUID()}`;
    const endpoint = `/admin/catalog-options/${kind}`;
    const { id } = await admin.json<Option>(
      endpoint,
      { method: "POST", data: { name } },
      201,
    );
    const option = `${endpoint}/${id}`;
    await admin.send(option, { method: "DELETE" }, 204);
    expect(await admin.json(`/${kind}`)).not.toContainEqual(
      expect.objectContaining({ id }),
    );
    await admin.send(option, { method: "PUT", data: { name, active: true } });
    expect(await admin.json(`/${kind}`)).toContainEqual(
      expect.objectContaining({ id, name }),
    );
    await admin.send(option, { method: "DELETE" }, 204);
  }
});

test("Admin xem trước CSV, xác nhận nháp và xuất bản sản phẩm", async ({
  admin,
  catalog,
}) => {
  const [skin] = await admin.json<Option[]>("/skin-types");
  const sku = `E2E-CSV-${randomUUID().slice(0, 12)}`;
  const columns = [
    "sku",
    "name",
    "category_id",
    "description",
    "cost_price_vnd",
    "list_price_vnd",
    "discount_percent",
    "skins",
    "ingredients",
    "image_url",
  ];
  const row = [
    sku,
    "Sản phẩm CSV kiểm thử",
    catalog.category.id,
    "Mô tả thử nghiệm",
    "20000",
    "60000",
    "0",
    skin.name,
    "Glycerin",
    "/images/products/MOC-CL-001.webp",
  ];
  const csv = [columns, row]
    .map((fields) =>
      fields
        .map((value) => `"${String(value).replaceAll('"', '""')}"`)
        .join(","),
    )
    .join("\n");
  const endpoint = "/admin/catalog-imports";
  const preview = await admin.json<{ batchId: string; validRows: number }>(
    `${endpoint}/preview-csv`,
    {
      method: "POST",
      multipart: {
        file: {
          name: "products.csv",
          mimeType: "text/csv",
          buffer: Buffer.from(csv),
        },
      },
    },
    201,
  );
  expect(preview.validRows).toBe(1);
  expect(
    await admin.json(`${endpoint}/batches/${preview.batchId}/confirm`, {
      method: "POST",
      data: { skipInvalidRows: false },
    }),
  ).toMatchObject({ createdDrafts: 1 });
  const drafts = await admin.json<{
    items: { id: number; payload: { sku: string } }[];
  }>(`${endpoint}/items`);
  const draft = drafts.items.find(({ payload }) => payload.sku === sku);
  if (!draft) throw new Error("Không tìm thấy sản phẩm nháp vừa nhập");
  const { productId } = await admin.json<{ productId: number }>(
    `${endpoint}/items/${draft.id}/publish`,
    {
      method: "POST",
      data: { active: true },
    },
  );
  expect(await admin.json(`/products/${productId}`)).toMatchObject({
    sku,
    stock: 0,
    price: 60000,
  });
});

test("Admin đặt quảng cáo đang chạy và storefront đọc đúng sản phẩm", async ({
  admin,
  catalog,
}) => {
  const now = Date.now();
  const ad = await admin.json<{ id: number }>(
    "/admin/advertisements",
    {
      method: "POST",
      data: {
        productId: catalog.product.id,
        startsAt: new Date(now - 1000).toISOString(),
        endsAt: new Date(now + 10 * 60_000).toISOString(),
      },
    },
    201,
  );
  expect(await admin.json("/advertisements/current")).toMatchObject({
    id: ad.id,
    productId: catalog.product.id,
    sellingPrice: catalog.product.price,
  });
});
