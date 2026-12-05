"use client";

import { FormEvent, useEffect, useRef, useState } from "react";
import { DashboardPager } from "@/components/layout/DashboardTable";
import { deliveryJson, deliveryRequest } from "./api";
import { DeliveryDetails } from "./DeliveryPanel";
import { ExchangeTasks } from "./ExchangeTasks";
import { ShipperOrderDialog } from "./ShipperOrderDialog";
import { ShipperOrderRow, ShipperOrderTable } from "./ShipperOrderTable";
import { OrderItems } from "@/features/orders/OrderItems";
import { api } from "@/lib/api";
import type { DeliveryFailureKind } from "@/types";
import { Delivery, DeliveryUser, formatDeliveryDate, formatMoney, labels, vietnamToday } from "./types";
import "./delivery.css";

function DeliveryTask({ initial, changed, onClose }: { initial: Delivery; changed: () => void; onClose: () => void }) {
  const [delivery, setDelivery] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [photo, setPhoto] = useState<File | null>(null);
  const [note, setNote] = useState("");
  const [failureKind, setFailureKind] = useState<DeliveryFailureKind>("SHIPPER_UNABLE");
  const [accident, setAccident] = useState(false);
  const [redeliveryDate, setRedeliveryDate] = useState("");
  const [reason, setReason] = useState("");
  const [collected, setCollected] = useState(false);
  const requestKey = useRef("");
  useEffect(() => { setDelivery(initial); }, [initial]);
  const cod = delivery.paymentMethod === "COD" && delivery.paymentStatus !== "PAID";
  const cancelled = delivery.orderStatus === "CANCELLED";
  const rescheduled = failureKind === "CUSTOMER_RESCHEDULED";
  const unreachable = failureKind === "CUSTOMER_UNREACHABLE";
  const today = vietnamToday();
  const canStart = !delivery.redeliveryDate || delivery.redeliveryDate <= today;
  const needsReason = failureKind === "SHIPPER_UNABLE" && !accident;

  async function act(path: string, options: RequestInit) {
    if (busy) return;
    setBusy(true); setError("");
    try {
      const updated = await deliveryRequest<Delivery>(`/shipper/deliveries/${delivery.orderId}/${path}`, options);
      setDelivery(current => ({ ...updated, items: updated.items ?? current.items }));
      changed();
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }
  function complete(event: FormEvent) {
    event.preventDefault();
    if (!photo || (cod && !collected)) return;
    if (photo.size > 5 * 1024 * 1024) { setError("Ảnh tối đa 5 MB"); return; }
    if (!requestKey.current) requestKey.current = crypto.randomUUID();
    const body = new FormData();
    body.set("photo", photo);
    body.set("note", note);
    body.set("requestKey", requestKey.current);
    body.set("codCollected", String(cod ? delivery.total : 0));
    void act("complete", { method: "POST", body });
  }
  return <ShipperOrderDialog orderId={delivery.orderId} busy={busy} onClose={onClose}>
    <p><span className="badge">{cancelled ? "Đã hủy đơn" : labels[delivery.status ?? ""] ?? "Chờ xử lý"}</span></p>
    <p><strong>{delivery.recipient}</strong> · <a href={`tel:${delivery.phone}`}>{delivery.phone}</a></p>
    <p>{delivery.address}</p>
    <p>Hạn giao cam kết · <strong>{delivery.promisedDate
      ? <>Hết ngày <time dateTime={delivery.promisedDate}>{formatDeliveryDate(delivery.promisedDate)}</time></>
      : "Chưa có hạn cam kết"}</strong></p>
    {delivery.revisedEta && <p>Dự kiến giao cập nhật · <time dateTime={delivery.revisedEta}>{formatDeliveryDate(delivery.revisedEta)}</time></p>}
    {!delivery.revisedEta && delivery.etaFrom && delivery.etaFrom !== delivery.promisedDate &&
      <p>Dự kiến giao từ · <time dateTime={delivery.etaFrom}>{formatDeliveryDate(delivery.etaFrom)}</time></p>}
    {delivery.redeliveryDate && <p>Ngày khách hẹn giao lại · <strong><time dateTime={delivery.redeliveryDate}>
      {formatDeliveryDate(delivery.redeliveryDate)}
    </time></strong></p>}
    {!cancelled && <p>{cod ? "Cần thu COD" : "Đã thanh toán"} · {formatMoney(delivery.total)}</p>}
    {!!delivery.items?.length && (
      <section>
        <h3>Sản phẩm cần giao</h3>
        <OrderItems items={delivery.items} showPrices={false} />
      </section>
    )}
    {error && <p role="alert" className="delivery-error">{error}</p>}
    {delivery.status === "ASSIGNED" && (canStart
      ? <button disabled={busy} onClick={() => void act("start", { method: "POST" })}>Nhận hàng và bắt đầu giao</button>
      : <p>Có thể nhận hàng và bắt đầu giao vào ngày khách đã hẹn.</p>)}
    {delivery.status === "OUT_FOR_DELIVERY" && <>
      <form onSubmit={complete} className="delivery-form">
        <h3>Xác nhận giao thành công</h3>
        <label>Ảnh gói hàng tại nơi bàn giao
          <input type="file" accept="image/jpeg,image/png" capture="environment" required disabled={busy}
            onChange={event => setPhoto(event.target.files?.[0] || null)} />
        </label>
        <small>JPEG hoặc PNG, tối đa 5 MB. Chụp gói hàng, hạn chế lấy mặt và thông tin riêng tư của người nhận.</small>
        <label>Ghi chú bàn giao
          <textarea maxLength={500} value={note} disabled={busy} onChange={event => setNote(event.target.value)} />
        </label>
        {cod && <label className="delivery-check"><input type="checkbox" checked={collected} disabled={busy}
          onChange={event => setCollected(event.target.checked)} required />
          Tôi đã thu đủ {formatMoney(delivery.total)} từ người nhận</label>}
        <button disabled={busy || !photo || (cod && !collected)}>{busy ? "Đang lưu…" : "Xác nhận đã giao"}</button>
      </form>
      <form className="delivery-form" onSubmit={event => {
        event.preventDefault();
        if ((rescheduled && (!redeliveryDate || redeliveryDate < today)) || (needsReason && !reason.trim())) return;
        void act("failed", deliveryJson("POST", {
          kind: failureKind === "SHIPPER_UNABLE" && accident ? "SHIPPER_ACCIDENT" : failureKind,
          reason: reason.trim(),
          ...(rescheduled && { redeliveryDate }),
        }));
      }}>
        <h3>Giao không thành công</h3>
        <label>Kết quả lần giao<select value={failureKind} disabled={busy} onChange={e => {
          setFailureKind(e.target.value as DeliveryFailureKind);
          setAccident(false); setReason(""); setRedeliveryDate("");
        }}>
          <option value="SHIPPER_UNABLE">Shipper chưa giao được</option>
          <option value="CUSTOMER_RESCHEDULED">Khách hẹn giao lại</option>
          <option value="CUSTOMER_UNREACHABLE">Không liên hệ được khách</option>
        </select></label>
        {failureKind === "SHIPPER_UNABLE" && <label className="delivery-check">
          <input type="checkbox" checked={accident} disabled={busy} onChange={event => setAccident(event.target.checked)} />
          Shipper gặp tai nạn, cần đổi người giao
        </label>}
        {rescheduled && <label>Ngày khách hẹn giao lại
          <input type="date" required min={today} value={redeliveryDate} disabled={busy}
            onChange={event => setRedeliveryDate(event.target.value)} />
        </label>}
        {unreachable && <p id="delivery-cancel-info">Xác nhận sẽ hủy đơn.
          {delivery.paymentMethod !== "COD" && delivery.paymentStatus === "PAID" && " Mộc sẽ xử lý hoàn tiền cho khách."}
        </p>}
        <label>{needsReason ? "Lý do" : "Ghi chú (không bắt buộc)"}
          <textarea required={needsReason} maxLength={500} value={reason} disabled={busy}
            onChange={event => setReason(event.target.value)} />
        </label>
        <button disabled={busy || (needsReason && !reason.trim()) || (rescheduled && (!redeliveryDate || redeliveryDate < today))}
          aria-describedby={unreachable ? "delivery-cancel-info" : undefined}
          className="delivery-secondary">
          {unreachable ? "Xác nhận hủy đơn" : rescheduled ? "Lưu ngày giao lại" : "Ghi nhận giao thất bại"}
        </button>
      </form>
    </>}
    {delivery.status === "FAILED" && !cancelled && <p>{delivery.failureKind === "SHIPPER_ACCIDENT"
      ? "Đang chờ quản trị viên phân công shipper khác."
      : "Cửa hàng sẽ kiểm tra và phân công giao lại."}</p>}
    {(delivery.status === "FAILED" || delivery.status === "DELIVERED") && <DeliveryDetails delivery={delivery} />}
  </ShipperOrderDialog>;
}

export function ShipperPage() {
  const [selected, setSelected] = useState<Delivery>();
  const [user, setUser] = useState<DeliveryUser | null>(null);
  const [items, setItems] = useState<Delivery[]>([]);
  const [page, setPage] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    let active = true;
    setLoading(true);
    void (async () => {
      try {
        const me = await api<DeliveryUser>("/auth/me");
        if (me.role !== "SHIPPER") throw new Error("Vui lòng đăng nhập bằng tài khoản Shipper.");
        if (!active) return;
        setUser(me);
        const result = await api<Delivery[]>(`/shipper/deliveries?page=${page}`);
        if (active) { setItems(result); setError(""); }
      } catch (e) { if (active) { setItems([]); setError((e as Error).message); } }
      finally { if (active) setLoading(false); }
    })();
    return () => { active = false; };
  }, [page, revision]);
  const openOrder = selected && (items.find(item => item.orderId === selected.orderId) ?? selected);
  return <main className="delivery-page">
    <header><p className="delivery-eyebrow">MỘC · GIAO HÀNG</p><h1>Công việc của tôi</h1>
      {user && <p>Xin chào {user.name}</p>}</header>
    {user && <ExchangeTasks kind="pickup" />}
    {user && <ExchangeTasks kind="delivery" />}
    <section className="shipper-queue" aria-labelledby="shipper-deliveries-heading">
      <header>
        <h2 id="shipper-deliveries-heading">Đơn giao của tôi</h2>
        <button className="delivery-secondary" type="button" disabled={loading} onClick={() => setRevision(v => v + 1)}>Làm mới</button>
      </header>
      {error && <p role="alert" className="delivery-error">{error}</p>}
      {loading && <p role="status">Đang tải đơn giao…</p>}
      {!loading && !error && !items.length && <p>Chưa có đơn giao ở trang này.</p>}
      {items.length > 0 && (
        <ShipperOrderTable label="Đơn giao của tôi" scheduleLabel="Hạn cam kết / Ngày hẹn">
          {items.map(item => {
            const scheduledDate = item.redeliveryDate ?? item.promisedDate;
            return (
              <ShipperOrderRow key={item.orderId} orderId={item.orderId} recipient={item.recipient}
                status={item.orderStatus === "CANCELLED" ? "Đã hủy đơn" : labels[item.status ?? ""] ?? "Chờ xử lý"}
                schedule={scheduledDate ? <time dateTime={scheduledDate}>{formatDeliveryDate(scheduledDate)}</time> : "—"}
                amount={item.orderStatus !== "CANCELLED" && item.paymentMethod === "COD" && item.paymentStatus !== "PAID"
                  ? formatMoney(item.total) : "—"}
                onOpen={() => setSelected(item)} />
            );
          })}
        </ShipperOrderTable>
      )}
      {user && <DashboardPager label="Phân trang đơn giao" page={page} more={items.length >= 25} busy={loading} onPage={next => {
        setItems([]);
        setPage(next);
      }} />}
      {openOrder && <DeliveryTask key={openOrder.orderId} initial={openOrder}
        changed={() => setRevision(v => v + 1)} onClose={() => setSelected(undefined)} />}
    </section>
  </main>;
}
