import { vietnamDate, type Order, type Product } from "./support/api";
import { expect, test } from "./support/fixtures";
import {
  assign,
  checkout,
  confirmAndAssign,
  deliveryProof,
} from "./support/orders";

type Delivery = {
  orderId: number;
  status: string;
  failureKind?: string;
  hasPhoto: boolean;
};
type Handover = {
  revision: number;
  status: string;
  expectedAmount: number;
  history: unknown[];
};
type Payroll = {
  revision: number;
  deliveryCount: number;
  totalPay: number;
  paidAt?: string;
};

test("Phân công, giao COD với ảnh, đối soát tiền và tính lương shipper", async ({
  admin,
  customer,
  catalog,
  shipper,
}) => {
  const { order } = await checkout(customer.api, catalog.product.id);
  await confirmAndAssign(admin, order.id, shipper.id);
  const promisePath = `/orders/${order.id}/delivery-promise`;
  const original = await customer.api.json<{ promised_date: string }>(
    promisePath,
  );
  const revisedDate = vietnamDate();
  await admin.send(
    `/admin/deliveries/${order.id}/eta`,
    {
      method: "PATCH",
      data: { date: revisedDate, reason: "Cập nhật lịch giao kiểm thử" },
    },
    204,
  );
  expect(await customer.api.json(promisePath)).toMatchObject({
    promised_date: original.promised_date,
    revised_eta: revisedDate,
    claimable: false,
  });
  await customer.api.send(
    `/orders/${order.id}/late-voucher`,
    { method: "POST" },
    400,
  );
  const label = await admin.send(`/admin/orders/${order.id}/shipping-label`);
  expect(label.headers()["content-type"]).toContain("application/pdf");
  const path = `/shipper/deliveries/${order.id}`;
  expect(
    await shipper.api.json<Delivery[]>("/shipper/deliveries"),
  ).toContainEqual(expect.objectContaining({ orderId: order.id }));
  await shipper.api.send(`${path}/start`, { method: "POST" });
  await admin.send(
    `/admin/orders/${order.id}`,
    { method: "PATCH", data: { status: "DELIVERED" } },
    400,
  );
  await shipper.api.send(
    `${path}/complete`,
    { method: "POST", multipart: deliveryProof(order.total - 1) },
    400,
  );
  const proof = deliveryProof(order.total);
  for (let attempt = 0; attempt < 2; attempt++) {
    expect(
      await shipper.api.json<Delivery>(`${path}/complete`, {
        method: "POST",
        multipart: proof,
      }),
    ).toMatchObject({ status: "DELIVERED", hasPhoto: true });
  }
  expect(await customer.api.json<Order>(`/orders/${order.id}`)).toMatchObject({
    status: "DELIVERED",
    payment: { status: "PAID", method: "COD" },
  });
  expect(
    (await customer.api.send(`/orders/${order.id}/delivery/photo`)).headers()[
      "content-type"
    ],
  ).toContain("image/jpeg");

  const handover = `${path}/cod-handover`;
  const verify = `/admin/orders/${order.id}/cod-handover`;
  const pending = await shipper.api.json<Handover>(handover);
  expect(pending).toMatchObject({
    status: "PENDING",
    expectedAmount: order.total,
  });
  const submitted = await shipper.api.json<Handover>(handover, {
    method: "POST",
    data: { revision: pending.revision },
  });
  const mismatch = await admin.json<Handover>(verify, {
    method: "POST",
    data: {
      revision: submitted.revision,
      amount: order.total - 1,
      note: "Chênh lệch kiểm thử",
    },
  });
  expect(mismatch.status).toBe("DISCREPANCY");
  const corrected = await shipper.api.json<Handover>(handover, {
    method: "POST",
    data: {
      revision: mismatch.revision,
      note: "Đã bổ sung tiền kiểm thử",
    },
  });
  const received = await admin.json<Handover>(verify, {
    method: "POST",
    data: {
      revision: corrected.revision,
      amount: order.total,
    },
  });
  expect(received.status).toBe("RECEIVED");
  expect(received.history).toHaveLength(4);

  const month = vietnamDate().slice(0, 7);
  const payroll = await shipper.api.json<Payroll>(
    `/shipper/payroll?month=${month}`,
  );
  expect(payroll.deliveryCount).toBe(1);
  const saved = await admin.json<Payroll>(
    `/admin/shipper-payroll/${shipper.id}?month=${month}`,
    {
      method: "PUT",
      data: {
        revision: payroll.revision,
        basePay: 100000,
        perDeliveryPay: 15000,
      },
    },
  );
  expect(saved.totalPay).toBe(115000);
  const previousMonth = new Date(`${month}-01T00:00:00Z`);
  previousMonth.setUTCDate(0);
  const archived = previousMonth.toISOString().slice(0, 7);
  const oldPath = `/admin/shipper-payroll/${shipper.id}`;
  const old = await admin.json<Payroll>(`${oldPath}?month=${archived}`, {
    method: "PUT",
    data: { revision: 0, basePay: 100000, perDeliveryPay: 15000 },
  });
  const paid = await admin.json<Payroll>(`${oldPath}/paid?month=${archived}`, {
    method: "POST",
    data: { revision: old.revision, deliveryCount: old.deliveryCount },
  });
  expect(paid.paidAt).toBeTruthy();
});

for (const kind of [
  "SHIPPER_UNABLE",
  "SHIPPER_ACCIDENT",
  "CUSTOMER_RESCHEDULED",
  "CUSTOMER_UNREACHABLE",
] as const) {
  test(`Xử lý lần giao thất bại: ${kind}`, async ({
    admin,
    customer,
    catalog,
    shipper,
    newShipper,
  }) => {
    const productId = catalog.product.id;
    const { stock } = await customer.api.json<Product>(
      `/products/${productId}`,
    );
    const { order } = await checkout(customer.api, productId);
    await confirmAndAssign(admin, order.id, shipper.id);
    const path = `/shipper/deliveries/${order.id}`;
    await customer.api.send(`${path}/start`, { method: "POST" }, 403);
    await shipper.api.send(`${path}/start`, { method: "POST" });
    const data = {
      kind,
      reason: "Lần giao kiểm thử",
      ...(kind === "CUSTOMER_RESCHEDULED"
        ? { redeliveryDate: vietnamDate() }
        : {}),
    };
    const failed = await shipper.api.json<Delivery>(`${path}/failed`, {
      method: "POST",
      data,
    });
    expect(failed).toMatchObject({
      failureKind: kind,
      status: kind === "CUSTOMER_RESCHEDULED" ? "ASSIGNED" : "FAILED",
    });

    if (kind === "CUSTOMER_UNREACHABLE") {
      expect(
        await customer.api.json<Order>(`/orders/${order.id}`),
      ).toMatchObject({ status: "CANCELLED", cancellationReason: kind });
      expect(
        (await customer.api.json<Product>(`/products/${productId}`)).stock,
      ).toBe(stock);
      return;
    }

    let next = shipper;
    if (kind === "SHIPPER_ACCIDENT") {
      await admin.send(
        `/admin/orders/${order.id}/delivery`,
        { method: "PUT", data: { shipperId: shipper.id } },
        400,
      );
      next = await newShipper();
      await assign(admin, order.id, next.id);
    } else if (kind === "SHIPPER_UNABLE") {
      await assign(admin, order.id, shipper.id);
    }
    await next.api.send(`${path}/start`, { method: "POST" });
    const delivered = await next.api.json<Delivery>(`${path}/complete`, {
      method: "POST",
      multipart: deliveryProof(order.total),
    });
    expect(delivered.status).toBe("DELIVERED");
  });
}
