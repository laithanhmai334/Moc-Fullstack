"use client";

import { useEffect, useState } from "react";
import { DashboardFacts, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { CodHandoverStatus } from "@/types";
import { deliveryPhoto } from "./api";
import { CodHandoverPanel } from "./CodHandoverPanel";
import { ParcelPanel, cancelledLabel, parcelLabel } from "./ParcelPanel";
import { ShipperAssignment } from "./ShipperAssignment";
import { ShippingLabelDownload } from "./ShippingLabelDownload";
import { Delivery, labels, formatDeliveryDate, formatMoney, formatTime, vietnamToday } from "./types";
import "./delivery.css";

export function ProofImage({ orderId }: { orderId: number }) {
  const [source, setSource] = useState("");
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    let url = "";
    void deliveryPhoto(orderId).then(blob => {
      if (active) { url = URL.createObjectURL(blob); setSource(url); }
    }).catch(e => { if (active) setError((e as Error).message); });
    return () => { active = false; if (url) URL.revokeObjectURL(url); };
  }, [orderId]);
  if (error) return <p role="alert">{error}</p>;
  return source ? <img className="delivery-proof" src={source} alt={`Ảnh bàn giao gói hàng của đơn ${orderId}`} />
    : <p>Đang tải ảnh giao hàng…</p>;
}

const eventLabels: Record<string, string> = { ...labels, ASSIGNED: "Đã phân công giao hàng" };

export function DeliveryDetails({ delivery, admin = false }: { delivery: Delivery; admin?: boolean }) {
  const status = delivery.orderStatus === "CANCELLED" ? "Đã hủy đơn"
    : delivery.custody === "WITH_SHIPPER" && delivery.status === "ASSIGNED" ? "Chờ giao lại"
    : delivery.status ? labels[delivery.status] : "Chờ cửa hàng phân công giao hàng";
  if (admin) return <section className="dashboard-section" aria-label="Tiến độ giao hàng">
    <h3>Tiến độ giao hàng</h3>
    <DashboardFacts label="Thông tin giao hàng">
      <tr><th scope="row">Trạng thái giao hàng</th><td>{delivery.orderStatus === "CANCELLED" ? cancelledLabel(delivery) : parcelLabel(delivery) ?? status}</td></tr>
      {delivery.failureKind && <tr><th scope="row">Sự cố giao hàng</th><td>{labels[delivery.failureKind]}</td></tr>}
      {delivery.redeliveryDate && <tr><th scope="row">Ngày khách hẹn giao lại</th><td>{formatDeliveryDate(delivery.redeliveryDate)}</td></tr>}
      {delivery.shipperName && <tr><th scope="row">Shipper</th><td>{delivery.shipperName}</td></tr>}
      {delivery.completedAt && <tr><th scope="row">Giao lúc</th><td>{formatTime(delivery.completedAt)}</td></tr>}
      {delivery.failureReason && <tr><th scope="row">Lý do giao thất bại</th><td>{delivery.failureReason}</td></tr>}
      {delivery.note && <tr><th scope="row">Ghi chú</th><td>{delivery.note}</td></tr>}
      {delivery.codCollected > 0 && <tr><th scope="row">Đã thu COD</th><td><strong>{formatMoney(delivery.codCollected)}</strong></td></tr>}
    </DashboardFacts>
    {delivery.events.length > 0 && <DashboardTable label="Lịch sử giao hàng" columns={["Thời điểm", "Sự kiện", "Ghi chú"]}>
      {delivery.events.map((event, index) => <tr key={`${event.createdAt}-${index}`}>
        <th scope="row"><time dateTime={event.createdAt}>{formatTime(event.createdAt)}</time></th>
        <td>{eventLabels[event.action] ?? event.action}</td><td>{event.note || "—"}</td>
      </tr>)}
    </DashboardTable>}
    {delivery.hasPhoto && <ProofImage orderId={delivery.orderId} />}
  </section>;

  return <section className="delivery-summary" aria-label="Tiến độ giao hàng">
    <strong>{status}</strong>
    {delivery.failureKind && <p>{labels[delivery.failureKind]}</p>}
    {delivery.redeliveryDate && <p>Ngày khách hẹn giao lại · {formatDeliveryDate(delivery.redeliveryDate)}</p>}
    {delivery.shipperName && <p>Shipper · {delivery.shipperName}</p>}
    {delivery.completedAt && <p>Giao lúc {formatTime(delivery.completedAt)}</p>}
    {delivery.failureReason && <p>Lý do giao thất bại · {delivery.failureReason}</p>}
    {delivery.note && <p>Ghi chú · {delivery.note}</p>}
    {delivery.codCollected > 0 && <p>Đã thu COD · {formatMoney(delivery.codCollected)}</p>}
    {delivery.events.length > 0 && <ol>{delivery.events.map((event, index) =>
      <li key={`${event.createdAt}-${index}`}>
        {formatTime(event.createdAt)} · {eventLabels[event.action] || event.action}
        {event.note && ` · ${event.note}`}
      </li>)}</ol>}
    {delivery.hasPhoto && <ProofImage orderId={delivery.orderId} />}
  </section>;
}

export function ShippingLabelLink({ orderId, orderStatus }: { orderId: number; orderStatus?: string }) {
  if (orderStatus !== "CONFIRMED" && orderStatus !== "SHIPPING" && orderStatus !== "DELIVERED") return null;
  return <ShippingLabelDownload className="chip delivery-shipping-label"
    path={`/admin/orders/${orderId}/shipping-label`} filename={`MV-GH-${orderId}.pdf`} label="Tải mã vận đơn (PDF)" />;
}

export function DeliveryPanel({ orderId, orderStatus, admin = false, canReconcileCod = admin, onCodChange }: {
  orderId: number;
  orderStatus?: string;
  admin?: boolean;
  canReconcileCod?: boolean;
  onCodChange?: (status: CodHandoverStatus) => void;
}) {
  const [delivery, setDelivery] = useState<Delivery | null>(null);
  const [error, setError] = useState("");
  const [assigning, setAssigning] = useState(false);
  const [assigned, setAssigned] = useState(false);
  useEffect(() => {
    const request = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    async function load() {
      let delay = 60_000;
      try {
        const result = await api<Delivery>(`/orders/${orderId}/delivery`, { signal: request.signal });
        if (request.signal.aborted) return;
        setDelivery(result);
        setError("");
        if ((result.orderStatus === "CANCELLED" && result.custody !== "RETURN_REQUESTED") || result.orderStatus === "DELIVERED" ||
            result.status === "DELIVERED") return;
        if (result.status === "ASSIGNED" || result.status === "OUT_FOR_DELIVERY") {
          delay = 15_000;
        }
      } catch (e) {
        if (!request.signal.aborted) setError(message(e));
      }
      if (!request.signal.aborted) timer = setTimeout(load, delay);
    }
    void load();
    return () => {
      request.abort();
      if (timer !== undefined) clearTimeout(timer);
    };
  }, [orderId, orderStatus, assigned]);
  const [scheduleError, setScheduleError] = useState("");
  const eta = delivery?.revisedEta ?? delivery?.promisedDate;
  const overdue = eta && eta < vietnamToday() && !delivery?.redeliveryDate;
  const canAssign = admin && !error && delivery && (!delivery.custody || delivery.custody === "AT_WAREHOUSE") &&
    ((delivery.orderStatus === "CONFIRMED" && !delivery.status)
      || (["CONFIRMED", "SHIPPING"].includes(delivery.orderStatus) && (delivery.status === "FAILED" || delivery.status === "ASSIGNED")));
  const accident = delivery?.failureKind === "SHIPPER_ACCIDENT";
  return (
    <>
      {error ? <p role="alert">{error}</p>
        : delivery ? <DeliveryDetails delivery={delivery} admin={admin} /> : <p>Đang tải tiến độ giao hàng…</p>}
      {admin && canReconcileCod && delivery?.custody &&
        <ParcelPanel key={delivery.parcelRevision} delivery={delivery} admin onChange={setDelivery} />}
      {admin && delivery?.custody === "WITH_SHIPPER" && delivery.status === "FAILED" &&
        ["CUSTOMER_UNREACHABLE","CUSTOMER_REFUSED"].includes(delivery.failureKind ?? "") &&
        <button type="button" className="chip" onClick={async () => {
          try {
            setDelivery(await api<Delivery>("/admin/orders/"+orderId+"/delivery",json("PUT",{shipperId:delivery.shipperId})));
          } catch(e) { setScheduleError(message(e)); }
        }}>Giao lại với shipper đang giữ hàng</button>}
      {!canAssign && scheduleError && <p role="alert">{scheduleError}</p>}
      {canReconcileCod && delivery?.status === "DELIVERED" && delivery.codCollected > 0 &&
        <CodHandoverPanel key={orderId} orderId={orderId} admin onChanged={onCodChange} />}
      {assigned && <p role="status">Đã phân công giao hàng.</p>}
      {admin && (
        <div className="delivery-order-actions">
          {canAssign && !overdue && !assigning && (
            <button className="primary" type="button" onClick={() => setAssigning(true)}>
              {delivery?.status === "ASSIGNED" ? "Đổi shipper" : accident ? "Phân công shipper thay thế" : delivery?.status === "FAILED" ? "Phân công giao lại" : "Phân công giao hàng"}
            </button>
          )}
          <ShippingLabelLink orderId={orderId} orderStatus={orderStatus} />
        </div>
      )}
      {canAssign && overdue && <form className="dashboard-toolbar" onSubmit={async event => {
        event.preventDefault();
        const input = Object.fromEntries(new FormData(event.currentTarget));
        setScheduleError("");
        try {
          await api(`/admin/deliveries/${orderId}/eta`, json("PATCH", input));
          setDelivery(current => current && { ...current, revisedEta: String(input.date) });
          setAssigning(true);
        } catch (e) { setScheduleError(message(e)); }
      }}>
        <p>Lịch giao đã qua. Cập nhật ngày dự kiến để tìm shipper.</p>
        <label>Ngày dự kiến mới<input name="date" type="date" min={vietnamToday()} required /></label>
        <label>Lý do đổi lịch<input name="reason" maxLength={500} required /></label>
        <button className="chip">Lưu lịch và tìm shipper</button>
        {scheduleError && <p role="alert">{scheduleError}</p>}
      </form>}
      {canAssign && !overdue && assigning && (
        <ShipperAssignment<Delivery> path={`/admin/orders/${orderId}/delivery`}
          excludedShipperId={accident || delivery?.status === "ASSIGNED" ? delivery?.shipperId : undefined}
          onClose={() => setAssigning(false)} onAssigned={result => {
          setDelivery(result);
          setAssigned(true);
          setAssigning(false);
        }} />
      )}
    </>
  );
}
