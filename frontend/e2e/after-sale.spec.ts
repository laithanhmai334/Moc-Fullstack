import { randomUUID } from "node:crypto";
import { shipping, type MocApi, type Product } from "./support/api";
import { expect, test } from "./support/fixtures";
import { checkout, completeViaAdmin, proofPhoto } from "./support/orders";

type Exchange = {
  id: number;
  status: string;
  hasPickupPhoto?: boolean;
  hasDeliveryPhoto?: boolean;
};
type ExchangeState = { requests: Exchange[]; exchangeDeadline: string };
type ReviewState = { reviewProducts: { productId: number }[] };

async function requestExchange(
  api: MocApi,
  orderId: number,
  productId: number,
  replacementProductId: number,
) {
  const { deliveryZone: _, ...contact } = shipping;
  const data = {
    requestKey: randomUUID(),
    reason: "Đổi sản phẩm kiểm thử",
    contact,
    items: [{ productId, quantity: 1, replacementProductId }],
  };
  const multipart = {
    request: {
      name: "request.json",
      mimeType: "application/json",
      buffer: Buffer.from(JSON.stringify(data)),
    },
    // Minimal MP4 signature accepted by the same validator exercised in ShopIntegrationTest.
    files: {
      name: "synthetic.mp4",
      mimeType: "video/mp4",
      buffer: Buffer.from("00000000667479700000000000000000", "hex"),
    },
  };
  const {
    requests: [exchange],
  } = await api.json<ExchangeState>(`/orders/${orderId}/exchanges`, {
    method: "POST",
    multipart,
  });
  expect(exchange.status).toBe("REQUESTED");
  return exchange;
}

test("Đổi hàng từ yêu cầu đến giao món thay thế và đánh giá đã xác minh", async ({
  admin,
  customer,
  shipper,
  catalog,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  await completeViaAdmin(admin, order.id);
  const exchange = await requestExchange(
    customer.api,
    order.id,
    catalog.product.id,
    catalog.replacement.id,
  );
  const ops = `/admin/exchanges/${exchange.id}`;
  await admin.send(ops, { method: "PATCH", data: { status: "APPROVED" } }, 204);
  await admin.send(
    `${ops}/pickup`,
    { method: "PUT", data: { shipperId: shipper.id } },
    204,
  );
  expect(
    (
      await customer.api.send(`/exchanges/${exchange.id}/return-label`)
    ).headers()["content-type"],
  ).toContain("application/pdf");
  expect(
    await shipper.api.json<Exchange[]>("/shipper/exchange-pickups"),
  ).toContainEqual(expect.objectContaining({ id: exchange.id }));
  await shipper.api.send(
    `/shipper/exchange-pickups/${exchange.id}/complete`,
    { method: "POST", multipart: { photo: proofPhoto } },
    204,
  );
  await admin.send(
    ops,
    { method: "PATCH", data: { status: "INSPECTED", note: "Đã kiểm tra mẫu" } },
    204,
  );
  await admin.send(
    `${ops}/replacement-delivery`,
    { method: "PUT", data: { shipperId: shipper.id } },
    204,
  );
  expect(
    (await admin.send(`${ops}/replacement-label`)).headers()["content-type"],
  ).toContain("application/pdf");
  expect(
    await shipper.api.json<Exchange[]>("/shipper/exchange-deliveries"),
  ).toContainEqual(expect.objectContaining({ id: exchange.id }));
  await shipper.api.send(
    `/shipper/exchange-deliveries/${exchange.id}/complete`,
    { method: "POST", multipart: { photo: proofPhoto } },
    204,
  );
  expect(await admin.json<Exchange>(ops)).toMatchObject({
    status: "COMPLETED",
    hasPickupPhoto: true,
    hasDeliveryPhoto: true,
  });

  const state = await customer.api.json<ReviewState>(
    `/orders/${order.id}/after-sale`,
  );
  expect(state.reviewProducts.map(({ productId }) => productId)).toEqual([
    catalog.replacement.id,
  ]);
  const review = {
    productId: catalog.replacement.id,
    rating: 5,
    content: "Sản phẩm kiểm thử, dùng tốt.",
  };
  const reviewPath = `/orders/${order.id}/reviews`;
  await customer.api.send(reviewPath, { method: "POST", data: review });
  await customer.api.send(
    reviewPath,
    { method: "POST", data: { ...review, rating: 4 } },
    400,
  );
  const publicReviews = `/products/${review.productId}/verified-reviews`;
  const eligibility = `/products/${review.productId}/review-eligibility`;
  expect(await customer.api.json(eligibility)).toEqual({ orderId: null });
  await admin.send(
    `/admin/reviews/${order.id}/${review.productId}`,
    { method: "PATCH", data: { visible: true } },
    204,
  );
  expect(await customer.api.json(publicReviews)).toContainEqual(
    expect.objectContaining({ content: review.content }),
  );
  await admin.send(
    `/admin/reviews/${order.id}/${review.productId}`,
    { method: "PATCH", data: { visible: false } },
    204,
  );
  expect(await customer.api.json(publicReviews)).toEqual([]);
});

test("Khách hủy yêu cầu đã duyệt trước khi lấy hàng và tồn thay thế được nhả lại", async ({
  admin,
  customer,
  catalog,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  await completeViaAdmin(admin, order.id);
  const replacementPath = `/products/${catalog.replacement.id}`;
  const stock = (await customer.api.json<Product>(replacementPath)).stock;
  const exchange = await requestExchange(
    customer.api,
    order.id,
    catalog.product.id,
    catalog.replacement.id,
  );
  await admin.send(
    `/admin/exchanges/${exchange.id}`,
    { method: "PATCH", data: { status: "APPROVED" } },
    204,
  );
  expect((await customer.api.json<Product>(replacementPath)).stock).toBe(
    stock - 1,
  );
  const cancelled = await customer.api.json<ExchangeState>(
    `/orders/${order.id}/exchanges/${exchange.id}/cancel`,
    { method: "POST" },
  );
  expect(cancelled.requests).toContainEqual(
    expect.objectContaining({ id: exchange.id, status: "CANCELLED" }),
  );
  expect((await customer.api.json<Product>(replacementPath)).stock).toBe(stock);
});

test("Admin từ chối yêu cầu và khách thấy lý do", async ({
  admin,
  customer,
  catalog,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  await completeViaAdmin(admin, order.id);
  const exchange = await requestExchange(
    customer.api,
    order.id,
    catalog.product.id,
    catalog.replacement.id,
  );
  const note = "Minh chứng kiểm thử chưa hợp lệ";
  await admin.send(
    `/admin/exchanges/${exchange.id}`,
    { method: "PATCH", data: { status: "REJECTED", note } },
    204,
  );
  expect(
    (await customer.api.json<ExchangeState>(`/orders/${order.id}/exchanges`))
      .requests,
  ).toContainEqual(
    expect.objectContaining({
      id: exchange.id,
      status: "REJECTED",
      decisionNote: note,
    }),
  );
});
