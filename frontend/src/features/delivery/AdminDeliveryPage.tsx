"use client";

import { Fragment, FormEvent, useEffect, useState } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { deliveryJson, deliveryRequest } from "./api";
import { DeliveryDetails, ShippingLabelLink } from "./DeliveryPanel";
import { Delivery, DeliveryUser, formatMoney, labels, vietnamToday } from "./types";
import "./delivery.css";

type EtaDates = {
  eta_from?: string | null;
  promised_date?: string | null;
  revised_eta?: string | null;
};

const displayDate = (value: string) => value.slice(0, 10).split("-").reverse().join("/");

function ReviseEta({ orderId, editable }: { orderId: number; editable: boolean }) {
  const [date, setDate] = useState("");
  const [reason, setReason] = useState("");
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);
  const [dates, setDates] = useState<EtaDates | null>(null);
  useEffect(() => {
    let active = true;
    deliveryRequest<EtaDates>(`/admin/deliveries/${orderId}/eta`)
      .then(value => { if (active) setDates(value); })
      .catch(e => { if (active) setStatus(e.message); });
    return () => { active = false; };
  }, [orderId]);
  async function save(event: FormEvent) {
    event.preventDefault();
    if (!date || date < vietnamToday()) {
      setStatus("Ngày dự kiến mới phải từ hôm nay trở đi");
      return;
    }
    setBusy(true);
    try {
      await deliveryRequest(`/admin/deliveries/${orderId}/eta`, deliveryJson("PATCH", { date, reason }));
      setDates(current => ({ ...current, revised_eta: date }));
      setStatus("Đã cập nhật ngày giao dự kiến");
    } catch (e) {
      setStatus((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return <form onSubmit={save}>
    {dates?.promised_date ? <>
      <p>Dự kiến ban đầu · <strong>{displayDate(dates.eta_from ?? dates.promised_date)} – {displayDate(dates.promised_date)}</strong></p>
      <p>Hạn cam kết · Hết ngày {displayDate(dates.promised_date)} (giờ Việt Nam)</p>
    </> : <p>{dates ? "Đơn chưa có ngày giao cam kết." : "Đang tải ngày giao dự kiến…"}</p>}
    {dates?.revised_eta && <p>Dự kiến hiện tại · {displayDate(dates.revised_eta)}</p>}
    {editable && dates?.promised_date && <>
    <label>Ngày giao dự kiến mới<input type="date" required min={vietnamToday()} value={date} onChange={e => setDate(e.target.value)} /></label>
    <label>Lý do đổi lịch<input required maxLength={500} value={reason} onChange={e => setReason(e.target.value)} /></label>
    <button disabled={busy || !dates?.promised_date || !date || date < vietnamToday() || !reason.trim()}>Cập nhật ngày giao dự kiến</button>
    </>}
    {status && <p role="status">{status}</p>}
  </form>;
}
export function AdminDeliveryPage() {
  const [expanded, setExpanded] = useState<number>();
  const [orders, setOrders] = useState<Delivery[]>([]);
  const [users, setUsers] = useState<DeliveryUser[]>([]);
  const [query, setQuery] = useState("");
  const [choices, setChoices] = useState<Record<number, string>>({});
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  useEffect(() => {
    let active = true;
    setLoading(true);
    void deliveryRequest<Delivery[]>(`/admin/deliveries?page=${page}`).then(result => {
      if (active) { setOrders(result); setError(""); }
    }).catch(e => { if (active) setError((e as Error).message); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [page, revision]);
  useEffect(() => {
    void deliveryRequest<DeliveryUser[]>("/admin/delivery/users").then(setUsers)
      .catch(e => setError((e as Error).message));
  }, []);
  async function search(event: FormEvent) {
    event.preventDefault(); setBusy(true); setError("");
    try { setUsers(await deliveryRequest<DeliveryUser[]>(`/admin/delivery/users?q=${encodeURIComponent(query)}`)); }
    catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }
  async function promote(user: DeliveryUser) {
    setBusy(true); setError(""); setNotice("");
    try {
      await deliveryRequest(`/admin/delivery/users/${user.id}/shipper`, { method: "PATCH" });
      setUsers(current => current.map(item => item.id === user.id ? { ...item, role: "SHIPPER" } : item));
      setNotice(`Đã cấp vai trò Shipper cho ${user.name}. Tài khoản này có thể vào /shipper.`);
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }
  async function assign(order: Delivery) {
    const shipperId = Number(choices[order.orderId] ?? order.shipperId);
    if (!shipperId || (order.failureKind === "SHIPPER_ACCIDENT" && shipperId === order.shipperId)) return;
    setBusy(true); setError(""); setNotice("");
    try {
      await deliveryRequest(`/admin/orders/${order.orderId}/delivery`, deliveryJson("PUT", { shipperId }));
      setRevision(v => v + 1); setNotice(`Đã phân công đơn #${order.orderId}.`);
    } catch (e) { setError((e as Error).message); }
    finally { setBusy(false); }
  }
  const shippers = users.filter(user => user.role === "SHIPPER");
  return <div className="delivery-page admin-delivery-page">
    <header className="dashboard-heading"><h1>Phân công giao hàng</h1>
      <p>Phân công đơn đã xác nhận và theo dõi kết quả bàn giao.</p></header>
    {error && <p role="alert" className="delivery-error">{error}</p>}
    {notice && <p role="status">{notice}</p>}
    <section className="delivery-card">
      <h2>Tài khoản Shipper</h2>
      <p>Shipper đăng ký tài khoản qua trang đăng ký hiện có. Tìm đúng email rồi cấp vai trò.</p>
      <form className="delivery-search" onSubmit={search}>
        <label>Tìm theo tên hoặc email<input value={query} maxLength={100} onChange={event => setQuery(event.target.value)} /></label>
        <button disabled={busy}>Tìm tài khoản</button>
      </form>
      <ul>{users.map(user => <li key={user.id}>
        {user.name} · {user.email} · {user.role === "SHIPPER" ? "Shipper" : "Khách hàng"}
        {user.role === "CUSTOMER" && <button className="delivery-secondary" disabled={busy}
          onClick={() => void promote(user)}>Cấp vai trò Shipper</button>}
      </li>)}</ul>
      <small>Tối đa 50 kết quả. Tìm email shipper để đưa tài khoản vào danh sách chọn bên dưới.</small>
    </section>
    <button className="delivery-secondary" disabled={loading || busy} onClick={() => setRevision(v => v + 1)}>Làm mới đơn giao</button>
    {loading ? <p role="status">Đang tải…</p> : orders.length > 0 && (
      <DashboardTable label="Đơn cần phân công" columns={["Đơn", "Người nhận", "Shipper", "Trạng thái giao", "Tổng tiền", "Thao tác"]} wide>
        {orders.map(order => {
          const accident = order.failureKind === "SHIPPER_ACCIDENT";
          const candidates = shippers.filter(user => !accident || user.id !== order.shipperId);
          const choice = choices[order.orderId] ?? (accident ? "" : order.shipperId ?? "");
          return (
            <Fragment key={order.orderId}>
              <tr>
                <th scope="row">#{order.orderId}</th><td>{order.recipient}</td><td>{order.shipperName ?? "Chưa phân công"}</td>
                <td>{order.orderStatus === "CANCELLED" ? "Đã hủy đơn" : accident ? "Cần đổi shipper"
                  : order.status ? labels[order.status] : "Chờ phân công"}</td>
                <td className="dashboard-number">{formatMoney(order.total)}</td>
                <td><button className="chip" aria-expanded={expanded === order.orderId}
                  onClick={() => setExpanded(expanded === order.orderId ? undefined : order.orderId)}>
                  {expanded === order.orderId ? "Đóng" : "Chi tiết"}
                </button></td>
              </tr>
              {expanded === order.orderId && <tr><td colSpan={6}><article className="delivery-card">
                <h2>Đơn #{order.orderId} · {formatMoney(order.total)}</h2>
                <p>{order.recipient} · {order.phone}</p><p>{order.address}</p>
                <ShippingLabelLink orderId={order.orderId} orderStatus={order.orderStatus} />
                {["CONFIRMED", "SHIPPING"].includes(order.orderStatus) &&
                  (!order.status || ["ASSIGNED", "FAILED"].includes(order.status)) && <div className="delivery-form">
                  {accident && <p>Shipper đã báo tai nạn. Chọn shipper khác để tiếp tục giao đơn. Khách sẽ thấy cập nhật trong chi tiết đơn hàng.</p>}
                  <label>{accident ? "Chọn shipper thay thế" : "Chọn shipper"}
                    <select disabled={busy} value={choice}
                      onChange={event => setChoices(current => ({ ...current, [order.orderId]: event.target.value }))}>
                      <option value="">Chọn tài khoản</option>
                      {!accident && order.shipperId && !shippers.some(user => user.id === order.shipperId) &&
                        <option value={order.shipperId}>{order.shipperName}</option>}
                      {candidates.map(user => <option key={user.id} value={user.id}>{user.name} · {user.email}</option>)}
                    </select>
                  </label>
                  <button disabled={busy || !Number(choice) || (accident && !candidates.some(user => user.id === Number(choice)))}
                    onClick={() => void assign(order)}>
                    {order.status === "FAILED" ? "Phân công giao lại" : "Lưu phân công"}
                  </button>
                </div>}
                <DeliveryDetails delivery={order} />
                <ReviseEta orderId={order.orderId} editable={["CONFIRMED", "SHIPPING"].includes(order.orderStatus)} />
              </article></td></tr>}
            </Fragment>
          );
        })}
      </DashboardTable>
    )}
    {!loading && !error && orders.length === 0 && <p>Chưa có đơn cần phân công ở trang này.</p>}
    <nav className="delivery-pagination" aria-label="Phân trang quản lý giao hàng">
      <button disabled={loading || busy || page === 0} onClick={() => setPage(v => v - 1)}>Trang trước</button>
      <span>Trang {page + 1}</span>
      <button disabled={loading || busy || orders.length < 25} onClick={() => setPage(v => v + 1)}>Trang sau</button>
    </nav>
  </div>;
}
