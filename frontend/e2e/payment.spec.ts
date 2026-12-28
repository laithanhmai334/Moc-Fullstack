import { randomUUID } from "node:crypto";
import { type Order, type Product } from "./support/api";
import { expect, test } from "./support/fixtures";
import { checkout, orderStatus } from "./support/orders";

test("Cổng thanh toán công khai báo các phương thức được bật", async ({
  actor,
}) => {
  const guest = await actor();
  expect(await guest.json("/payment-options")).toMatchObject({
    sepayEnabled: expect.any(Boolean),
  });
});

test.describe("SePay Checkout với IPN tổng hợp", () => {
  const secret = process.env.E2E_SEPAY_IPN_SECRET;
  test.skip(
    process.env.E2E_SEPAY_SANDBOX !== "1" || !secret,
    "Cần cấu hình SePay Checkout cục bộ để gửi sự kiện IPN thử",
  );

  for (const cancelFirst of [false, true]) {
    test(
      cancelFirst
        ? "Tiền đến sau hủy xuất hiện trong danh sách đối soát"
        : "Xác minh số tiền và xử lý IPN gửi lại",
      async ({ admin, customer, catalog, actor }) => {
        const gateway = await actor();
        const { order } = await checkout(customer.api, catalog.product.id, {
          method: "SEPAY",
        });
        const orderPath = `/orders/${order.id}`;
        const { invoice } = await customer.api.json<{ invoice: string }>(
          `${orderPath}/sepay`,
          { method: "POST" },
        );
        if (cancelFirst)
          await customer.api.send(`${orderPath}/cancel`, { method: "POST" });

        const receipt = {
          notification_type: "ORDER_PAID",
          order: {
            order_invoice_number: invoice,
            order_status: "CAPTURED",
            order_currency: "VND",
            order_amount: order.total,
          },
          transaction: {
            id: randomUUID(),
            transaction_id: randomUUID(),
            transaction_status: "APPROVED",
            transaction_type: "PAYMENT",
            payment_method: "BANK_TRANSFER",
            transaction_currency: "VND",
            transaction_amount: order.total,
          },
        };
        const ipn = "/payments/sepay/ipn";
        const post = { method: "POST", data: receipt };
        const headers = { "X-Secret-Key": secret! };
        await gateway.send(ipn, post, 401);
        await gateway.send(
          ipn,
          {
            ...post,
            headers,
            data: {
              ...receipt,
              transaction: {
                ...receipt.transaction,
                transaction_amount: order.total - 1,
              },
            },
          },
          400,
        );
        expect((await customer.api.json<Order>(orderPath)).payment.status).toBe(
          "UNPAID",
        );
        for (let retry = 0; retry < 2; retry++) {
          expect(await gateway.json(ipn, { ...post, headers })).toEqual({
            success: true,
          });
        }
        expect((await customer.api.json<Order>(orderPath)).payment.status).toBe(
          "PAID",
        );

        if (cancelFirst) {
          expect(
            await admin.json(`/admin/orders?issues=true&orderId=${order.id}`),
          ).toContainEqual(
            expect.objectContaining({ id: order.id, status: "CANCELLED" }),
          );
        } else {
          expect((await orderStatus(admin, order.id, "CONFIRMED")).status).toBe(
            "CONFIRMED",
          );
          expect(
            await customer.api.json<Order>(`${orderPath}/cancel`, {
              method: "POST",
            }),
          ).toMatchObject({ status: "CANCELLED", refundStatus: "REVIEW" });
        }
      },
    );
  }
});

test.describe("SePay Sandbox", () => {
  test.skip(
    process.env.E2E_SEPAY_SANDBOX !== "1",
    "Chỉ chạy khi môi trường đã bật SePay Sandbox",
  );

  test("Đơn chờ thanh toán, khóa xác nhận và cho hủy khi chưa nhận tiền", async ({
    admin,
    customer,
    catalog,
  }) => {
    const { api } = customer;
    expect(await api.json("/payment-options")).toMatchObject({
      sepayEnabled: true,
    });
    const path = `/products/${catalog.product.id}`;
    const { stock } = await api.json<Product>(path);
    const { order } = await checkout(api, catalog.product.id, {
      method: "SEPAY",
    });
    expect(order).toMatchObject({
      status: "PENDING",
      payment: { method: "SEPAY", status: "UNPAID" },
      paymentExpiresAt: expect.any(String),
    });
    await admin.send(
      `/admin/orders/${order.id}`,
      { method: "PATCH", data: { status: "CONFIRMED" } },
      400,
    );
    const cancelled = await api.json<Order>(`/orders/${order.id}/cancel`, {
      method: "POST",
    });
    expect(cancelled.status).toBe("CANCELLED");
    expect((await api.json<Product>(path)).stock).toBe(stock);
  });
});
