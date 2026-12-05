"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, ApiError, message } from "@/lib/api";
import type { Order } from "@/types";

export default function SepayReturnPage() {
  type PaymentStatus = { order: Order; reviewRequired: boolean };
  const [result, setResult] = useState<PaymentStatus & { guest?: boolean }>();
  const [error, setError] = useState("");
  const [waiting, setWaiting] = useState(true);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const invoice = params.get("invoice");
    const guestOrder = params.get("guestOrder");
    if (!invoice || !/^MOC[a-f0-9]{32}$/.test(invoice)) {
      setError("Không tìm thấy mã thanh toán hợp lệ.");
      setWaiting(false);
      return;
    }
    const request = new AbortController();
    setWaiting(true);
    setError("");
    const accountStatus = () => api<PaymentStatus>("/payments/sepay/attempts/" + invoice, { signal: request.signal });
    const load = guestOrder && /^[1-9]\d{0,18}$/.test(guestOrder)
      ? api<PaymentStatus>(`/guest/orders/${guestOrder}/sepay/${invoice}`, { signal: request.signal })
        .then(value => ({ ...value, guest: true }))
        .catch(error => {
          if (error instanceof ApiError && error.status === 404) return accountStatus();
          throw error;
        })
      : accountStatus();
    void load
      .then(value => { if (!request.signal.aborted) setResult(value); })
      .catch(error => { if (!request.signal.aborted) setError(message(error)); })
      .finally(() => { if (!request.signal.aborted) setWaiting(false); });
    return () => request.abort();
  }, [revision]);

  const paid = result?.order.payment.status === "PAID";
  return (
    <main className="admin-product-detail">
      <h1>Kết quả thanh toán SePay Sandbox</h1>
      {error ? <p className="error" role="alert">{error}</p>
        : <p role="status">{waiting ? "Đang kiểm tra thanh toán…"
          : result?.reviewRequired ? "Giao dịch cần đối soát. Vui lòng liên hệ cửa hàng trước khi thanh toán tiếp."
          : paid ? "Đơn #" + result?.order.id + " đã thanh toán thành công."
          : "Chưa nhận được xác nhận từ SePay. Kiểm tra lại trước khi thanh toán tiếp."}</p>}
      <div className="dashboard-toolbar">
        {!paid && <button className="chip" disabled={waiting} onClick={() => setRevision(value => value + 1)}>Kiểm tra lại</button>}
        {result && <Link className="chip" href={`${result.guest ? "/guest-order" : "/orders"}/${result.order.id}`}>Xem đơn hàng</Link>}
      </div>
    </main>
  );
}
