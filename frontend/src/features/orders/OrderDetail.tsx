"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api, ApiError, json, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { Order } from "@/types";
import { OrderProgress, OrderStatusBadge } from "./OrderProgress";
import { OrderItems } from "./OrderItems";
import { CancelOrderButton } from "./CancelOrderButton";
import { OrderPaymentPanel } from "./OrderPaymentPanel";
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
  const base = admin ? "/admin/orders" : guest ? "/guest/orders" : "/orders";
  const path = `${base}/${id}`;
  const followDelivery = order?.status === "SHIPPING" || order?.status === "CONFIRMED" || order?.refundStatus === "PENDING";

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

  const waitingForPayment = order?.status === "PENDING" && order.payment?.method === "SEPAY" && order.payment.status !== "PAID";

  return (
    <>
      <div className="order-detail-heading">
        <Link className="chip" href={admin ? "/admin?tab=orders" : "/orders"}>← Danh sách đơn hàng</Link>
        <h1>Đơn #{id}</h1>
      </div>
      {order && guest && ready && !sessionUnavailable && !user && (
        <GuestOrderNotice returnTo={`/guest-order/${id}`} delivered={order.status === "DELIVERED"} />
      )}
      {error && <p role="alert" className="error">{error} <button className="chip" onClick={() => setRevision(n => n + 1)}>Tải lại</button></p>}
      {!order ? !error && <p role="status">Đang tải đơn hàng…</p> : (
        <article className="order-card">
          {placed && order.status === "PENDING" && <p role="status"><strong>Đã đặt hàng.</strong> {waitingForPayment ? "Vui lòng hoàn tất chuyển khoản bên dưới." : "Mộc sẽ xác nhận đơn trong thời gian sớm nhất."}</p>}
          <p><OrderStatusBadge order={order} /></p>
          <div aria-live="polite">
            {order.deliveryReassigned && order.status === "SHIPPING" &&
              <p>Mộc đã phân công shipper khác để tiếp tục giao đơn hàng của bạn.</p>}
            {order.redeliveryDate && order.status === "SHIPPING" &&
              <p>Ngày hẹn giao lại · <strong><time dateTime={order.redeliveryDate}>{formatDeliveryDate(order.redeliveryDate)}</time></strong></p>}
            {order.cancellationReason === "CUSTOMER_UNREACHABLE" &&
              <p>Đơn đã hủy vì shipper không liên hệ được với người nhận.</p>}
            {order.refundStatus === "PENDING" && <p>Mộc đang xử lý hoàn tiền chuyển khoản.</p>}
            {order.refundStatus === "REFUNDED" && <p>Tiền đã được hoàn về tài khoản thanh toán ban đầu.</p>}
            {order.refundStatus === "REVIEW" && <p>Mộc đang đối soát khoản chuyển khoản để xử lý hoàn tiền.</p>}
          </div>
          {waitingForPayment && order.paymentExpiresAt && <p>Thanh toán trước {new Date(order.paymentExpiresAt).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}.</p>}
          <OrderPaymentPanel order={order} admin={admin} path={path} />
          <OrderProgress order={order} />
          <p>{order.recipient} · {order.phone}</p>
          <p>{order.address}</p>
          <h2>Sản phẩm trong đơn</h2>
          <OrderItems items={order.items} />
          <p><strong>Tổng tiền {money(order.total)}</strong></p>
          {!guest && !admin && order.status !== "CANCELLED" && <DeliveryPromisePanel orderId={order.id} />}
          {!guest && order.status !== "CANCELLED" && <DeliveryPanel key={order.id}
            orderId={order.id} orderStatus={order.status} admin={admin} />}
          {!guest && !admin && order.status === "DELIVERED" && <AfterSalePanel orderId={order.id} />}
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
            <button className="primary" disabled={busy || !order.payment || (order.payment.method !== "COD" && order.payment.status !== "PAID")}
              onClick={confirm}>{busy ? "Đang lưu…" : "Xác nhận đơn"}</button>
          )}
        </article>
      )}
    </>
  );
}
