"use client";

import { offsetFilterPages, usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import Link from "next/link";
import { FormEvent, useEffect, useRef, useState } from "react";
import { DashboardPager } from "@/components/layout/DashboardTable";
import { deliveryJson, deliveryRequest } from "./api";
import { ParcelPanel, IncomingParcels, awaitingReturn, cancelledLabel, parcelLabel } from "./ParcelPanel";
import { DeliveryDetails } from "./DeliveryPanel";
import { CodHandoverPanel } from "./CodHandoverPanel";
import { useCodStatus } from "./CodLimits";
import { ShipperOrderTable } from "./ShipperOrderTable";
import { OrderItems } from "@/features/orders/OrderItems";
import { codOrderLabel } from "@/features/orders/OrderProgress";
import { api } from "@/lib/api";
import type { DeliveryFailureKind } from "@/types";
import { Delivery, DeliveryUser, formatDeliveryDate, formatMoney, labels, vietnamToday } from "./types";
import "./delivery.css";

const deliveryColumns = [
  "Đơn", "Người nhận", "Sản phẩm", "Trạng thái giao", "Lịch giao", "Tổng tiền", "Thanh toán",
];
const paymentNames: Record<string, string> = {
  COD: "COD", SEPAY: "SePay", BANK_TRANSFER: "Chuyển khoản", VNPAY: "VNPay", MOMO: "MoMo",
};

function DeliverySchedule({ item }: { item: Delivery }) {
  const { etaFrom, promisedDate, revisedEta, redeliveryDate } = item;
  const currentDate = redeliveryDate ?? revisedEta;
  if (item.orderStatus === "CANCELLED" || !(currentDate || promisedDate || etaFrom)) return "—";
  return (
    <>
      {currentDate && (
        <small><strong>{redeliveryDate ? "Hẹn giao lại" : "Dự kiến mới"} · <time dateTime={currentDate}>{formatDeliveryDate(currentDate)}</time></strong></small>
      )}
      {promisedDate && (
        <small>
          Hạn cam kết · <time dateTime={promisedDate}>{formatDeliveryDate(promisedDate)}</time>
        </small>
      )}
      {!currentDate && etaFrom && etaFrom !== promisedDate && (
        <small>Dự kiến từ · <time dateTime={etaFrom}>{formatDeliveryDate(etaFrom)}</time></small>
      )}
    </>
  );
}

function DeliveryPayment({ item }: { item: Delivery }) {
  const method = paymentNames[item.paymentMethod] ?? item.paymentMethod;
  const paid = item.paymentStatus === "PAID";
  const due = item.paymentMethod === "COD" && !paid && item.orderStatus !== "CANCELLED";
  return (
    <>
      <strong>{method}</strong>
      <small>{paid ? "Đã thanh toán" : due ? "Cần thu khi giao" : "Chưa thanh toán"}</small>
      {item.codCollected > 0 && <small>Đã thu COD · {formatMoney(item.codCollected)}</small>}
    </>
  );
}

function DeliveryTask({ initial }: { initial: Delivery }) {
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
  const cod = delivery.paymentMethod === "COD" && delivery.paymentStatus !== "PAID";
  const paused = delivery.custody && !["AT_WAREHOUSE","WITH_SHIPPER"].includes(delivery.custody);
  const returning = awaitingReturn(delivery);
  useEffect(() => {
    if (delivery.status === "DELIVERED" || (delivery.orderStatus === "CANCELLED" && !returning)) return;
    const request = new AbortController();
    const timer = setInterval(async () => {
      try {
        const result = await api<Delivery>("/orders/"+delivery.orderId+"/delivery",{signal:request.signal});
        if (!request.signal.aborted) setDelivery(current => (current.parcelRevision ?? 0) > (result.parcelRevision ?? 0) ? current : result);
      } catch(e) { if (!request.signal.aborted) setError((e as Error).message); }
    },15000);
    return () => { clearInterval(timer); request.abort(); };
  },[delivery.orderId,delivery.status,delivery.orderStatus,returning]);
  const cancelled = delivery.orderStatus === "CANCELLED";
  const rescheduled = failureKind === "CUSTOMER_RESCHEDULED";
  const customerFailure = failureKind === "CUSTOMER_UNREACHABLE" || failureKind === "CUSTOMER_REFUSED";
  const today = vietnamToday();
  const canStart = !delivery.redeliveryDate || delivery.redeliveryDate <= today;
  const needsReason = failureKind === "SHIPPER_UNABLE" && !accident;
  const scheduledRetry = delivery.orderStatus === "SHIPPING" && (delivery.failureKind === "CUSTOMER_RESCHEDULED" || (delivery.status === "ASSIGNED" && delivery.custody === "WITH_SHIPPER"));
  const newCod = cod && !cancelled && delivery.status === "ASSIGNED" && !scheduledRetry;
  const [codRevision, setCodRevision] = useState(0);
  const limits = useCodStatus(newCod || delivery.status === "DELIVERED", codRevision);
  const assignedFailure = scheduledRetry ? "Shipper không thể giao lại" : "Shipper không thể tới lấy hàng";

  async function act(path: string, options: RequestInit) {
    if (busy) return;
    setBusy(true); setError("");
    try {
      const updated = await deliveryRequest<Delivery>(`/shipper/deliveries/${delivery.orderId}/${path}`, options);
      setDelivery(current => ({ ...updated, items: updated.items ?? current.items }));
    } catch (e) { setError((e as Error).message); setCodRevision(v => v + 1); }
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
  return <section className="shipper-delivery-detail">
    <p><span className="badge">{cancelled ? cancelledLabel(delivery) : codOrderLabel(delivery.codHandoverStatus)
      ?? parcelLabel(delivery) ?? labels[delivery.status ?? ""] ?? "Chờ xử lý"}</span></p>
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
        <OrderItems items={delivery.items} />
      </section>
    )}
    {error && <p role="alert" className="delivery-error">{error}</p>}
    {(newCod || delivery.status === "DELIVERED") && limits.summary}
    {(!cancelled || returning) && delivery.custody && delivery.custody !== "DELIVERED" && delivery.custody !== "AT_WAREHOUSE" && <ParcelPanel delivery={delivery}
      key={delivery.parcelRevision} onChange={setDelivery} />}
    {!cancelled && !paused && delivery.status === "ASSIGNED" && <>
      {canStart
        ? <button disabled={busy || (newCod && limits.blocked)} onClick={() => void act("start", { method: "POST" })}>
            {scheduledRetry ? "Bắt đầu giao lại" : "Nhận hàng và bắt đầu giao"}
          </button>
        : <p>Có thể bắt đầu giao vào ngày khách đã hẹn.</p>}
      <details className="shipper-assignment-issue">
        <summary>{assignedFailure}</summary>
        <form className="delivery-form" onSubmit={event => {
          event.preventDefault();
          if (!reason.trim()) return;
          void act("failed", deliveryJson("POST", {
            kind: scheduledRetry ? "SHIPPER_UNABLE" : "SHIPPER_PICKUP_UNABLE",
            assignedAt: delivery.assignedAt,
            reason: reason.trim(),
          }));
        }}>
          <label>Lý do <textarea maxLength={500} required value={reason} disabled={busy}
            onChange={event => setReason(event.target.value)} /></label>
          <button disabled={busy || !reason.trim()} className="delivery-secondary">Gửi báo cáo để phân công lại</button>
        </form>
      </details>
    </>}
    {!cancelled && !paused && delivery.status === "OUT_FOR_DELIVERY" && <>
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
          assignedAt: delivery.assignedAt,
          startedAt: delivery.startedAt,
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
          <option value="CUSTOMER_REFUSED">Khách từ chối nhận hàng</option>
        </select></label>
        {failureKind === "SHIPPER_UNABLE" && <label className="delivery-check">
          <input type="checkbox" checked={accident} disabled={busy} onChange={event => setAccident(event.target.checked)} />
          Shipper gặp tai nạn, cần đổi người giao (không tính lỗi)
        </label>}
        {rescheduled && <label>Ngày khách hẹn giao lại
          <input type="date" required min={today} value={redeliveryDate} disabled={busy}
            onChange={event => setRedeliveryDate(event.target.value)} />
        </label>}
        {customerFailure && <p id="delivery-cancel-info">Lần giao này được lưu vào lịch sử. Sau ba lần giao thất bại do khách, Admin sẽ xem xét hủy đơn.</p>}
        <label>{needsReason ? "Lý do" : "Ghi chú (không bắt buộc)"}
          <textarea required={needsReason} maxLength={500} value={reason} disabled={busy}
            onChange={event => setReason(event.target.value)} />
        </label>
        <button disabled={busy || (needsReason && !reason.trim()) || (rescheduled && (!redeliveryDate || redeliveryDate < today))}
          aria-describedby={customerFailure ? "delivery-cancel-info" : undefined}
          className="delivery-secondary">
          {rescheduled ? "Lưu ngày giao lại" : "Ghi nhận giao thất bại"}
        </button>
      </form>
    </>}
    {delivery.status === "FAILED" && !cancelled && !paused && delivery.custody !== "WITH_SHIPPER" && <p>{delivery.failureKind === "SHIPPER_ACCIDENT"
      ? "Đang chờ quản trị viên phân công shipper khác."
      : "Cửa hàng sẽ kiểm tra và phân công giao lại."}</p>}
    {(delivery.status === "FAILED" || delivery.status === "DELIVERED") && <DeliveryDetails delivery={delivery} />}
    {delivery.status === "DELIVERED" && delivery.codCollected > 0 &&
      <CodHandoverPanel key={delivery.orderId} orderId={delivery.orderId}
        onChanged={status => {
          setDelivery(current => ({ ...current, codHandoverStatus: status }));
          setCodRevision(v => v + 1);
        }} />}
  </section>;
}

export function ShipperDeliveryPage({ id }: { id: string }) {
  const [delivery, setDelivery] = useState<Delivery>();
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const request = new AbortController();
    void api<Delivery>(`/orders/${id}/delivery`, { signal: request.signal }).then(result => {
      if (!request.signal.aborted) setDelivery(result);
    }).catch((e: Error) => {
      if (!request.signal.aborted) setError(e.message);
    });
    return () => request.abort();
  }, [id, revision]);

  return <main className="delivery-page shipper-workspace-page">
    <Link className="shipper-order-link" href="/shipper">← Đơn giao của tôi</Link>
    <header className="dashboard-heading"><h1>Đơn giao #{id}</h1></header>
    {delivery ? <DeliveryTask initial={delivery} /> : error ? (
      <div className="shipper-delivery-detail">
        <p role="alert" className="delivery-error">{error}</p>
        <button type="button" className="delivery-secondary" onClick={() => {
          setError("");
          setRevision(value => value + 1);
        }}>Thử lại</button>
      </div>
    ) : <p role="status">Đang tải đơn giao…</p>}
  </main>;
}

const deliveryPage = offsetFilterPages<Delivery>(25, false);
function displayStatus(item: Delivery) {
  return item.orderStatus === "CANCELLED" ? cancelledLabel(item) : codOrderLabel(item.codHandoverStatus)
    ?? parcelLabel(item) ?? labels[item.status ?? ""] ?? "Chờ xử lý";
}
const deliveryFields: FilterField<Delivery>[] = [
  ["Mã đơn", "number", d => d.orderId],
  ["Người nhận", "text", d => d.recipient],
  ["Sản phẩm", "text", d => d.items?.map(i => i.productName)],
  ["Trạng thái", "text", displayStatus],
  ["Ngày giao", "date", d => d.redeliveryDate ?? d.revisedEta ?? d.promisedDate],
  ["Tổng tiền", "number", d => d.total],
  ["Thanh toán", "text", d => d.paymentMethod],
  ["COD đã thu", "number", d => d.codCollected],
];

export function ShipperPage() {
  const [user, setUser] = useState<DeliveryUser | null>(null);
  const [normalItems, setItems] = useState<Delivery[]>([]);
  const [page, setPage] = useState(0);
  const [openCod, setOpenCod] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const limits = useCodStatus(!!user, revision);
  const advanced = usePagedTableFilter("đơn giao", deliveryFields, "/shipper/deliveries?openCod=" + openCod, deliveryPage, revision);
  const items = advanced.active ? advanced.rows ?? [] : normalItems;
  useEffect(() => {
    let active = true;
    setLoading(true);
    void (async () => {
      try {
        const me = await api<DeliveryUser>("/auth/me");
        if (me.role !== "SHIPPER") throw new Error("Vui lòng đăng nhập bằng tài khoản Shipper.");
        if (!active) return;
        setUser(me);
        const result = await api<Delivery[]>(`/shipper/deliveries?page=${page}&openCod=${openCod}`);
        if (active) { setItems(result); setError(""); }
      } catch (e) { if (active) { setItems([]); setError((e as Error).message); } }
      finally { if (active) setLoading(false); }
    })();
    return () => { active = false; };
  }, [page, revision, openCod]);
  return <main className="delivery-page shipper-workspace-page">
    <header className="dashboard-heading"><h1 id="shipper-deliveries-heading">Đơn giao của tôi</h1>
      {user && <p>Xin chào {user.name}</p>}
    </header>
    {limits.summary}
    {user && <IncomingParcels revision={revision} />}
    <section className="shipper-queue" aria-labelledby="shipper-deliveries-heading">
      <div className="dashboard-toolbar shipper-delivery-toolbar">
        {user && <label className="delivery-check">
          <input type="checkbox" checked={openCod} onChange={event => {
            setOpenCod(event.target.checked); setPage(0); setItems([]);
          }} /> <span>Chỉ xem đơn còn phải đối soát COD</span>
        </label>}
        <button className="delivery-secondary" type="button" disabled={loading} onClick={() => setRevision(v => v + 1)}>Làm mới</button>
      </div>
      {error && <p role="alert" className="delivery-error">{error}</p>}
      {user && advanced.control}
      {!advanced.active && loading && <p role="status">Đang tải đơn giao…</p>}
      {!advanced.active && !loading && !error && !items.length && <p>{openCod ? "Không có đơn còn phải đối soát COD ở trang này." : "Chưa có đơn giao ở trang này."}</p>}
      {items.length > 0 && (
        <ShipperOrderTable label="Danh sách đơn giao" columns={deliveryColumns} className="shipper-delivery-table">
          {items.map(item => (
            <tr key={item.orderId}>
              <th scope="row"><Link className="shipper-order-link" href={`/shipper/deliveries/${item.orderId}`}
                aria-label={`Chi tiết đơn #${item.orderId}`}>#{item.orderId}</Link></th>
              <td>{item.recipient}</td>
              <td className="shipper-order-products">
                {item.items?.length
                  ? <OrderItems items={item.items} preview />
                  : <small>Chưa có thông tin sản phẩm</small>}
              </td>
              <td>
                <span className={`badge order-status-badge${item.orderStatus === "CANCELLED" ? " order-status-badge-cancelled" : ""}`}>
                  {displayStatus(item)}
                </span>
              </td>
              <td><DeliverySchedule item={item} /></td>
              <td className="shipper-table-amount"><strong>{formatMoney(item.total)}</strong></td>
              <td><DeliveryPayment item={item} /></td>
            </tr>
          ))}
        </ShipperOrderTable>
      )}
      {advanced.active ? advanced.pager : user && <DashboardPager label="Phân trang đơn giao" page={page} more={items.length >= 25} busy={loading} onPage={next => {
        setItems([]);
        setPage(next);
      }} />}
    </section>
  </main>;
}
