"use client";

import { useState } from "react";
import { api, json, message } from "@/lib/api";
import type { Order } from "@/types";

type Checkout = {
  action: string;
  fields: {
    name: string;
    value: string;
  }[];
};

export function SepayPayment({
  order,
  admin = false,
  path,
}: {
  order: Order;
  admin?: boolean;
  path: string;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const paid = order.payment?.status === "PAID";

  async function pay() {
    setBusy(true);
    setError("");

    try {
      const result = await api<Checkout>(
        `${path}/sepay`,
        json("POST", {}),
      );

      if (
        result.action !==
        "https://pay-sandbox.sepay.vn/v1/checkout/init"
      ) {
        throw new Error("Địa chỉ thanh toán không hợp lệ");
      }

      const form = document.createElement("form");
      form.method = "POST";
      form.action = result.action;
      form.hidden = true;

      for (const field of result.fields) {
        const input = document.createElement("input");
        input.type = "hidden";
        input.name = field.name;
        input.value = field.value;
        form.appendChild(input);
      }

      document.body.appendChild(form);
      form.submit();
    } catch (err) {
      setError(message(err));
      setBusy(false);
    }
  }

  if (order.status === "CANCELLED") {
    return (
      <section className="bank-payment">
        <strong>Đơn hàng đã hủy</strong>
        <p>
          {paid
            ? "Đã ghi nhận thanh toán. Vui lòng liên hệ cửa hàng để kiểm tra giao dịch."
            : "Không tiếp tục thanh toán đơn này."}
        </p>
      </section>
    );
  }

  return (
    <section className="bank-payment">
      <strong>SePay Sandbox · Chuyển khoản QR thử nghiệm</strong>

      <p role="status">
        {paid
          ? "Đã thanh toán · SePay đã xác nhận"
          : "Chưa nhận được xác nhận thanh toán từ SePay"}
      </p>

      {!paid &&
        order.status === "PENDING" &&
        (admin ? (
          <p>
            Hệ thống tự cập nhật khi nhận thông báo IPN hợp lệ từ
            SePay.
          </p>
        ) : (
          <button
            type="button"
            className="primary"
            disabled={busy}
            onClick={() => void pay()}
          >
            {busy ? "Đang mở SePay…" : "Thanh toán qua SePay Sandbox"}
          </button>
        ))}

      {!paid && <button type="button" className="chip"
        onClick={() => window.dispatchEvent(new Event("moc-order-payment-updated"))}>Kiểm tra thanh toán</button>}
      <p className="muted">
        Giao dịch giả lập trong môi trường Sandbox, không phát sinh
        tiền thật.
      </p>

      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </section>
  );
}
