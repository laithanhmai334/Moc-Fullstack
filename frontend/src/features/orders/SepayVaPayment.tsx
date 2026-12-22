"use client";

import { DashboardFacts } from "@/components/layout/DashboardTable";

import { useEffect, useState, type FormEvent } from "react";
import { api, json, message, money } from "@/lib/api";
import { SepayPayment } from "./SepayPayment";
import type { Order, SepayVaStatus } from "@/types";
import { useStore } from "@/providers/StoreProvider";

export function SepayVaPayment({ order, admin = false, path }: { order: Order; admin?: boolean; path: string }) {
  const { user } = useStore();
  const canDecide = admin && user?.role === "ADMIN";
  const [data, setData] = useState<SepayVaStatus>();
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [reconciling, setReconciling] = useState(false);
  const [queued, setQueued] = useState(false);
  const [reconcileError, setReconcileError] = useState("");
  const [recording, setRecording] = useState(false);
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
  async function reconcile() {
    setReconcileError("");
    setReconciling(true);
    try {
      await api<void>(`${path}/sepay-va/reconcile`, { method: "POST" });
      setQueued(true);
      refresh();
    } catch (error) {
      setReconcileError(message(error));
    } finally {
      setReconciling(false);
    }
  }
  async function recordRefund(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setReconcileError("");
    setRecording(true);
    const form = new FormData(event.currentTarget);
    try {
      await api<void>(`${path}/sepay-va/external-refund`, json("POST", {
        amount: data?.externalRefundDue,
        reference: String(form.get("reference") ?? "").trim(),
        note: String(form.get("note") ?? "").trim(),
      }));
      refresh();
    } catch (error) { setReconcileError(message(error)); }
    finally { setRecording(false); }
  }
  if (!data) return error
    ? <p className="error" role="alert">{error} <button className="chip" onClick={refresh}>Thử lại</button></p>
    : <p role="status">Đang tải thông tin thanh toán…</p>;
  if (!data.available) return <SepayPayment order={order} admin={admin} path={path} />;

  const cancelled = data.orderStatus === "CANCELLED" || orderCancelled;
  const received = data.paid_amount ?? 0;
  const retained = received - (data.refundedAmount ?? 0);
  const excess = retained > (data.amount ?? order.total);
  const complete = paid || (data.amount != null && retained === data.amount);
  const details = [
    ["Ngân hàng", data.bank_name],
    ["Tài khoản VA", data.va_number],
    ["Chủ tài khoản", data.account_name],
    ["Cần thanh toán", money(data.amount ?? order.total)],
  ];
  return (
    <section className="bank-payment sepay-va-payment" aria-label="Thanh toán chuyển khoản SePay">
      <strong>Chuyển khoản SePay Sandbox</strong>
      {cancelled ? (
        <>
          <p>Đơn hàng đã hủy. Vui lòng dừng thanh toán.</p>
          {retained > 0 && <p>Đã nhận {money(received)}. Cửa hàng còn cần xử lý {money(retained)}.</p>}
          {(data.refundedAmount ?? 0) > 0 && <p>Đã ghi nhận hoàn {money(data.refundedAmount ?? 0)}.</p>}
        </>
      ) : excess ? (
        <p role="status">Đã nhận {money(received)}, cao hơn số tiền của đơn. Cửa hàng cần đối soát khoản chuyển này.</p>
      ) : complete ? (
        <p role="status">Đã thanh toán · SePay đã xác nhận.</p>
      ) : !data.remote_id ? (
        <p role="status">Đang tạo tài khoản thanh toán. Bấm kiểm tra lại để lấy mã QR.</p>
      ) : (
        <>
          {data.qr_url && <img className="sepay-va-qr" src={data.qr_url} alt="Mã QR chuyển khoản SePay" width={260} height={260} />}
          {admin ? <DashboardFacts label="Thông tin chuyển khoản SePay">
            {details.map(([label, value]) => value && <tr key={label}><th scope="row">{label}</th><td>{value}</td></tr>)}
          </DashboardFacts> : <dl>
            {data.bank_name && <div><dt>Ngân hàng</dt><dd>{data.bank_name}</dd></div>}
            <div><dt>Tài khoản VA</dt><dd>{data.va_number}</dd></div>
            {data.account_name && <div><dt>Chủ tài khoản</dt><dd>{data.account_name}</dd></div>}
            <div><dt>Cần thanh toán</dt><dd>{money(data.amount ?? order.total)}</dd></div>
          </dl>}
          {received > 0 ? <p role="status">Đã nhận {money(received)}. Vui lòng liên hệ cửa hàng để kiểm tra phần còn thiếu.</p>
            : <p role="status">Trạng thái được cập nhật khi SePay xác nhận giao dịch. Nếu vừa chuyển khoản, hãy kiểm tra lại trước khi chuyển thêm.</p>}
        </>
      )}
      {data.last_error && <p role="status">{admin ? data.last_error : "Cửa hàng cần kiểm tra giao dịch. Vui lòng thử lại sau."}</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {(!complete || cancelled || error || (admin && data.reconciliationEnabled)) && <button type="button" className="chip" onClick={refresh} disabled={loading}>
        {loading ? "Đang kiểm tra…" : "Kiểm tra thanh toán"}
      </button>}
      {canDecide && data.reconciliationEnabled && <>
        {queued && <p role="status">Đã gửi yêu cầu đối soát. Bấm kiểm tra thanh toán để xem kết quả mới.</p>}
        <button type="button" className="chip" onClick={() => void reconcile()}
          disabled={loading || reconciling || data.reconciliationPending}>
          {data.reconciliationPending ? "Đang đối soát với SePay…" : reconciling ? "Đang gửi…" : "Yêu cầu đối soát SePay"}
        </button>
      </>}
      {reconcileError && <p className="error" role="alert">{reconcileError}</p>}
      {canDecide && order.disputeStatus !== "REFUND" && (data.externalRefundDue ?? 0) > 0 && (
        <details>
          <summary>Ghi nhận khoản đã hoàn ngoài hệ thống</summary>
          <form className="dashboard-form" onSubmit={recordRefund}>
            <p>Số tiền cần hoàn {money(data.externalRefundDue ?? 0)}. Chỉ ghi nhận sau khi đã kiểm tra giao dịch hoàn.</p>
            <label>Mã giao dịch hoàn tiền <input name="reference" required maxLength={100} /></label>
            <label>Ghi chú đối soát <textarea name="note" required maxLength={500} /></label>
            <button className="chip" disabled={recording || loading || reconciling}>
              {recording ? "Đang ghi nhận…" : "Xác nhận đã hoàn"}
            </button>
          </form>
        </details>
      )}
    </section>
  );
}
