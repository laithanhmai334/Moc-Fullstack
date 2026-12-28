"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { DashboardFacts } from "@/components/layout/DashboardTable";
import { api, ApiError, json, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { Order } from "@/types";
import { OrderProgress, OrderStatusBadge, orderActionLabels } from "./OrderProgress";
import { OrderItems } from "./OrderItems";
import { CancelOrderButton } from "./CancelOrderButton";
import { OrderPaymentPanel } from "./OrderPaymentPanel";
import { Faults } from "@/features/faults/Faults";
import { OrderDisputePanel } from "./OrderDisputePanel";
import { GuestOrderNotice } from "./GuestOrderNotice";
import { DeliveryPromisePanel } from "@/features/delivery/DeliveryPromisePanel";
import { DeliveryPanel } from "@/features/delivery/DeliveryPanel";
import { formatDeliveryDate } from "@/features/delivery/types";
import { AfterSalePanel } from "@/features/aftersale/AfterSalePanel";

export function OrderDetail({ id, placed = false, admin = false, guest = false }: {
  id: string; placed?: boolean; admin?: boolean; guest?: boolean;
}) {
  const { endSession, user, ready, sessionUnavailable } = useStore();
  const router = useRouter();
  const [order, setOrder] = useState<Order>();
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [canRestock, setCanRestock] = useState(true);
  const base = admin ? "/admin/orders" : guest ? "/guest/orders" : "/orders";
  const path = `${base}/${id}`;
  const canDecide = admin && user?.role === "ADMIN";
  const followDelivery = order?.status === "SHIPPING" || order?.status === "CONFIRMED"
    || order?.refundStatus === "PENDING" || Boolean(order?.disputeStatus);

  useEffect(() => {
    const request = new AbortController();
    const load = () => api<Order>(path, { signal: request.signal })
      .then(value => { setOrder(value); setError(""); })
      .catch(error => {
        if (request.signal.aborted) return;
        if (guest && error instanceof ApiError && error.status === 404) {
          setOrder(undefined);
          setError("Không mở được đơn hàng trên trình duyệt này. Hãy thử mở lại bằng trình duyệt đã dùng để đặt hàng.");
        } else if (error instanceof ApiError && error.status === 401) endSession();
        else setError(message(error));
      });
    void load();
    window.addEventListener("moc-order-payment-updated", load);
    return () => { request.abort(); window.removeEventListener("moc-order-payment-updated", load); };
  }, [path, revision, endSession, guest]);

  useEffect(() => {
    if (!followDelivery) return;
    const request = new AbortController();
    const timer = window.setInterval(() => {
      void api<Order>(path, { signal: request.signal }).then(value => {
        if (!request.signal.aborted) setOrder(value);
      }).catch(() => { /* The next refresh retries transient errors. */ });
    }, 15_000);
    return () => { request.abort(); window.clearInterval(timer); };
  }, [followDelivery, path]);

  async function claim() {
    setBusy(true);
    try {
      await api(`${path}/claim`, json("POST", {}));
      router.replace(`/orders/${id}`);
    } catch (error) {
      setError(message(error));
      setBusy(false);
    }
  }

  async function confirm() {
    setBusy(true);
    try { setOrder(await api<Order>(path, json("PATCH", { status: "CONFIRMED" }))); setError(""); }
    catch (error) { setError(message(error)); }
    finally { setBusy(false); }
  }

  async function updateCancellation(event: FormEvent<HTMLFormElement>, action: "cancel" | "stock-return") {
    event.preventDefault();
    const note = String(new FormData(event.currentTarget).get("note") ?? "").trim();
    setBusy(true);
    try {
      const form = new FormData(event.currentTarget);
      const items = action === "stock-return" && !canRestock ? order?.items.map(line => ({
        productId: line.productId, good: Number(form.get("good-"+line.productId))
      })) : undefined;
      setOrder(await api<Order>(`${path}/${action}`, json("POST", { note, resellable: canRestock, items })));
      setError("");
    } catch (error) { setError(message(error)); }
    finally { setBusy(false); }
  }

  const waitingForPayment = order?.status === "PENDING" && order.payment?.method === "SEPAY"
    && order.payment.status !== "PAID" && !order.paymentReviewStatus && !order.disputeStatus;

  return (
    <>
      <div className="order-detail-heading">
        <Link className="chip" href={admin ? "/admin?tab=orders" : "/orders"}>← Danh sách đơn hàng</Link>
        <h1>Đơn #{id}</h1>
      </div>
      {order && guest && ready && !sessionUnavailable && !user && (
        <GuestOrderNotice delivered={order.status === "DELIVERED"} />
      )}
      {error && <p role="alert" className="error">{error} <button className="chip" onClick={() => setRevision(n => n + 1)}>Tải lại</button></p>}
      {!order ? !error && <p role="status">Đang tải đơn hàng…</p> : (
        <article className="order-card">
          {placed && order.status === "PENDING" && <p role="status"><strong>Đã đặt hàng.</strong> {waitingForPayment ? "Vui lòng hoàn tất chuyển khoản bên dưới." : "Mộc sẽ xác nhận đơn trong thời gian sớm nhất."}</p>}
          {admin ? <DashboardFacts label="Thông tin đơn hàng">
            <tr><th scope="row">Trạng thái đơn</th><td><OrderStatusBadge order={order} admin /></td></tr>
            {order.actionStatus && <tr><th scope="row">Việc cần xử lý</th><td>
              {orderActionLabels[order.actionStatus]}
              {order.actionStatus === "REPLACEMENT_ASSIGNMENT" && <> · <Link className="textlink" href="/admin?tab=exchanges">Yêu cầu đổi hàng</Link></>}
              {order.actionStatus === "PICKUP_ASSIGNMENT" && <> · <Link className="textlink" href="/admin?tab=exchanges&status=PICKUP_ASSIGNMENT">Phân công lấy hàng</Link></>}
            </td></tr>}
            <tr><th scope="row">Người nhận</th><td>{order.recipient}</td></tr>
            <tr><th scope="row">Số điện thoại</th><td>{order.phone}</td></tr>
            <tr><th scope="row">Địa chỉ giao hàng</th><td>{order.address}</td></tr>
            <tr><th scope="row">Tổng tiền</th><td><strong>{money(order.total)}</strong></td></tr>
          </DashboardFacts> : <p><OrderStatusBadge order={order} /></p>}
          <div aria-live="polite">
            {order.deliveryReassigned && order.status === "SHIPPING" &&
              <p>Mộc đã phân công shipper khác để tiếp tục giao đơn hàng của bạn.</p>}
            {order.redeliveryDate && order.status === "SHIPPING" &&
              <p>Ngày hẹn giao lại · <strong><time dateTime={order.redeliveryDate}>{formatDeliveryDate(order.redeliveryDate)}</time></strong></p>}
            {order.cancellationReason === "CUSTOMER_UNREACHABLE" &&
              <p>Đơn đã hủy sau khi shop đối chiếu các lần giao thất bại do người nhận.</p>}
            {order.cancellationReason === "STORE_CANCELLED" && <p>Cửa hàng đã hủy đơn.</p>}
            {order.cancellationReason === "PAYMENT_EXPIRED" && <p>Đơn đã hết hạn thanh toán.</p>}
            {order.refundStatus === "PENDING" && <p>Mộc đang xử lý hoàn tiền chuyển khoản.</p>}
            {order.refundStatus === "REFUNDED" && <p>Mộc đã hoàn tiền chuyển khoản.</p>}
            {order.refundStatus === "REVIEW" && <p>Mộc đang đối soát khoản chuyển khoản để xử lý hoàn tiền.</p>}
          </div>
          {waitingForPayment && order.paymentExpiresAt && <p>Thanh toán trước {new Date(order.paymentExpiresAt).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}.</p>}
          <OrderPaymentPanel order={order} admin={admin} path={path} />
          <OrderDisputePanel order={order} path={path} staff={admin} canDecide={canDecide}
            onUpdated={() => setRevision(value => value + 1)} />
          {guest && order.cancellationReason === "CUSTOMER_UNREACHABLE" && <Faults guestOrder={id} />}
          <OrderProgress order={order} />
          {!admin && <><p>{order.recipient} · {order.phone}</p><p>{order.address}</p></>}
          <h2>Sản phẩm trong đơn</h2>
          <OrderItems items={order.items} table={admin} />
          {!admin && <p><strong>Tổng tiền {money(order.total)}</strong></p>}
          {!guest && !admin && order.status !== "CANCELLED" && <DeliveryPromisePanel orderId={order.id} />}
          {!guest && (order.status !== "CANCELLED" || (admin && order.stockReturnStatus)) && order.disputeStatus !== "PAYMENT" && <DeliveryPanel key={`${order.id}-${order.stockReturnStatus}`}
            orderId={order.id} orderStatus={order.status} admin={admin}
            canReconcileCod={canDecide}
            onCodChange={status => setOrder(current => current && { ...current, codHandoverStatus: status })} />}
          {!guest && !admin && order.status === "DELIVERED" && order.disputeStatus !== "NOT_RECEIVED"
            && <AfterSalePanel orderId={order.id} />}
          {!admin && <CancelOrderButton order={order} path={path} onCancelled={setOrder} />}
          {guest && user && (
            <div className="order-cancel-actions">
              <p>Thêm đơn này vào lịch sử để xem lại, đánh giá hoặc yêu cầu đổi hàng sau khi nhận.</p>
              <button type="button" className="chip" disabled={busy} onClick={() => void claim()}>
                {busy ? "Đang thêm…" : "Thêm vào lịch sử mua hàng"}
              </button>
            </div>
          )}
          {admin && order.status === "PENDING" && (
            <button className="primary" disabled={busy || !order.payment || order.paymentReviewStatus === "NEEDS_REVIEW"
              || order.disputeStatus === "PAYMENT"
              || (order.payment.method !== "COD" && order.payment.status !== "PAID")}
              onClick={confirm}>{busy ? "Đang lưu…" : "Xác nhận đơn"}</button>
          )}
          {canDecide && ["PENDING", "CONFIRMED", "SHIPPING"].includes(order.status) && (
            <details className="order-cancel-actions">
              <summary>Hủy đơn hàng</summary>
              <form className="dashboard-form" onSubmit={event => void updateCancellation(event, "cancel")}>
                <label>Lý do hủy đơn <textarea name="note" required maxLength={500} /></label>
                {order.status === "SHIPPING" && <p>Kho sẽ xác nhận kiện hoàn trước khi nhập lại tồn bán.</p>}
                <button className="chip" disabled={busy}>Xác nhận hủy đơn</button>
              </form>
            </details>
          )}
          {admin && order.stockReturnStatus === "RETURN_IN_TRANSIT" && (
            <form className="dashboard-form" onSubmit={event => void updateCancellation(event, "stock-return")}>
              <h2>Nhận kiện hoàn về kho</h2>
              <label>Tình trạng hàng
                <select value={canRestock ? "resellable" : "damaged"}
                  onChange={event => setCanRestock(event.target.value === "resellable")}>
                  <option value="resellable">Đủ số lượng và còn bán được</option>
                  <option value="damaged">Thiếu hàng hoặc hàng không thể bán lại</option>
                </select>
              </label>
              {!canRestock && order.items.map(line => <label key={line.productId}>
                {line.productName} · Số còn bán được trên {line.quantity}
                <input required name={"good-"+line.productId} type="number" min="0" max={line.quantity} defaultValue="0" />
              </label>)}
              <label>Ghi chú kiểm hàng <textarea name="note" required={!canRestock} maxLength={500} /></label>
              <button className="chip" disabled={busy}>Xác nhận kho đã nhận kiện</button>
            </form>
          )}
          {admin && order.stockReturnStatus === "RETURN_RECEIVED" && <section><p>Kho đã nhận và kiểm tra kiện hoàn.</p>
            {order.items.map(item => item.returnedGood != null && <p key={item.productId}>{item.productName} · Nhập lại {item.returnedGood}/{item.quantity}</p>)}
          </section>}
        </article>
      )}
    </>
  );
}
