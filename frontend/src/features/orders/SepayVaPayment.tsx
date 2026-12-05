"use client";

import { useEffect, useState } from "react";
import { api, message, money } from "@/lib/api";
import { SepayPayment } from "./SepayPayment";
import type { Order, SepayVaStatus } from "@/types";

export function SepayVaPayment({ order, admin = false, path }: { order: Order; admin?: boolean; path: string }) {
  const [data, setData] = useState<SepayVaStatus>();
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const paid = order.payment.status === "PAID";
  const orderStatus = order.status;
  const orderCancelled = orderStatus === "CANCELLED";

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError("");
    void api<SepayVaStatus>(`${path}/sepay-va`, { signal: request.signal }).then(value => {
      if (request.signal.aborted) return;
      setData(value);
      if (revision > 0 || (value.available && (
          (value.orderStatus && value.orderStatus !== orderStatus)
          || (!paid && value.amount != null && value.amount === value.paid_amount)
      ))) window.dispatchEvent(new Event("moc-order-payment-updated"));
    }).catch(error => {
      if (!request.signal.aborted) setError(message(error));
    }).finally(() => {
      if (!request.signal.aborted) setLoading(false);
    });
    return () => request.abort();
  }, [path, revision, paid, orderStatus]);

  const refresh = () => setRevision(value => value + 1);
  if (!data) return error
    ? <p className="error" role="alert">{error} <button className="chip" onClick={refresh}>Thử lại</button></p>
    : <p role="status">Đang tải thông tin thanh toán…</p>;
  if (!data.available) return <SepayPayment order={order} admin={admin} path={path} />;

  const cancelled = data.orderStatus === "CANCELLED" || orderCancelled;
  const received = data.paid_amount ?? 0;
  const complete = paid || (data.amount != null && received === data.amount);
  return (
    <section className="bank-payment sepay-va-payment" aria-label="Thanh toán chuyển khoản SePay">
      <strong>Chuyển khoản SePay Sandbox</strong>
      {cancelled ? (
        <>
          <p>Đơn hàng đã hủy. Vui lòng dừng thanh toán.</p>
          {received > 0 && <p>Đã nhận {money(received)}. Vui lòng liên hệ cửa hàng để kiểm tra giao dịch.</p>}
        </>
      ) : complete ? (
        <p role="status">Đã thanh toán · SePay đã xác nhận.</p>
      ) : !data.remote_id ? (
        <p role="status">Đang tạo tài khoản thanh toán. Bấm kiểm tra lại để lấy mã QR.</p>
      ) : (
        <>
          {data.qr_url && <img className="sepay-va-qr" src={data.qr_url} alt="Mã QR chuyển khoản SePay" width={260} height={260} />}
          <dl>
            {data.bank_name && <div><dt>Ngân hàng</dt><dd>{data.bank_name}</dd></div>}
            <div><dt>Tài khoản VA</dt><dd>{data.va_number}</dd></div>
            {data.account_name && <div><dt>Chủ tài khoản</dt><dd>{data.account_name}</dd></div>}
            <div><dt>Cần thanh toán</dt><dd>{money(data.amount ?? order.total)}</dd></div>
          </dl>
          {received > 0 ? <p role="status">Đã nhận {money(received)}. Vui lòng liên hệ cửa hàng để kiểm tra phần còn thiếu.</p>
            : <p role="status">Trạng thái được cập nhật khi SePay xác nhận giao dịch. Nếu vừa chuyển khoản, hãy kiểm tra lại trước khi chuyển thêm.</p>}
        </>
      )}
      {data.last_error && <p role="status">{admin ? data.last_error : "Cửa hàng cần kiểm tra giao dịch. Vui lòng thử lại sau."}</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {(!complete || cancelled || error) && <button type="button" className="chip" onClick={refresh} disabled={loading}>
        {loading ? "Đang kiểm tra…" : "Kiểm tra thanh toán"}
      </button>}
    </section>
  );
}
