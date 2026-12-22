"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError, message, money, statusLabel } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import { isLongId } from "@/lib/ids";
import type { Order } from "@/types";
import { OrderStatusBadge, orderActionLabels } from "./OrderProgress";
import { OrderItems } from "./OrderItems";
import { GuestOrderNotice } from "./GuestOrderNotice";

import { usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";

const PAGE_SIZE = 20;
const orderFields: FilterField<Order>[] = [
  ["Mã đơn", "number", row => row.id],
  ["Ngày đặt", "date", row => row.createdAt],
  ["Người nhận", "text", row => row.recipient],
  ["Sản phẩm", "text", row => row.items.map(item => item.productName)],
  ["SKU", "text", row => row.items.flatMap(item => item.sku ? [item.sku] : [])],
  ["Trạng thái đơn", "choice", row => row.status, statusLabel],
  ["Thanh toán", "choice", row => row.payment?.status, { PAID: "Đã thanh toán", UNPAID: "Chưa thanh toán" }],
  ["Phương thức", "choice", row => row.payment?.method, { COD: "COD", SEPAY: "SePay" }],
  ["Tổng tiền", "number", row => row.total],
];
const adminOrderFields: FilterField<Order>[] = [
  ...orderFields,
  ["Trạng thái xử lý", "choice", row => row.actionStatus, orderActionLabels],
  ["Đối soát COD", "choice", row => row.codHandoverStatus, {
    PENDING: "Chưa bàn giao", SUBMITTED: "Chờ cửa hàng đối soát",
    DISCREPANCY: "Có chênh lệch", RECEIVED: "Cửa hàng đã nhận đủ", ADJUSTED: "Đã chốt chênh lệch",
  }],
];

function loadOrders(path: string, size: number, before: string | undefined, signal: AbortSignal) {
  const query = new URLSearchParams({ limit: String(size + 1) });
  if (before) query.set("before", before);
  return api<Order[]>(path + (path.includes("?") ? "&" : "?") + query, { signal });
}

async function loadOrderFilterPage(path: string, _page: number, cursor: string | undefined, signal: AbortSignal) {
  const size = 99;
  const result = await loadOrders(path, size, cursor, signal);
  const rows = result.slice(0, size);
  return { rows, next: result.length > size ? String(rows[size - 1].id) : undefined };
}

// Older guest cookies may only authorize the individual receipt URL.
function GuestOrderLookup() {
  const router = useRouter();
  const [error, setError] = useState("");
  function openOrder(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const id = String(new FormData(event.currentTarget).get("orderId") ?? "").trim().replace(/^#/, "");
    if (!isLongId(id)) {
      setError("Nhập mã đơn hàng hợp lệ.");
      return;
    }
    setError("");
    router.push(`/guest-order/${id}`);
  }

  return (
    <details>
      <summary>Mở đơn cũ bằng mã</summary>
      <form className="dashboard-toolbar" aria-label="Mở đơn cũ bằng mã" onSubmit={openOrder}>
        <label>Mã đơn hàng<input name="orderId" type="search" inputMode="numeric" maxLength={20} placeholder="VD: #123" /></label>
        <button className="chip" type="submit">Mở đơn</button>
        {error && <p className="error" role="alert">{error}</p>}
      </form>
    </details>
  );
}

export function OrderList({ admin = false, guest = false }: { admin?: boolean; guest?: boolean }) {
  const { endSession, sessionUnavailable } = useStore();
  const [issues, setIssues] = useState(false);
  const [actionStatus, setActionStatus] = useState("");
  const [cursors, setCursors] = useState<string[]>([]);
  const [revision, setRevision] = useState(0);
  const [normalOrders, setOrders] = useState<Order[]>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const before = cursors.at(-1);
  const base = admin ? "/admin/orders" : guest ? "/guest/orders" : "/orders";

  const adminQuery = new URLSearchParams();
  if (admin && issues) adminQuery.set("issues", "true");
  if (admin && actionStatus) adminQuery.set("actionStatus", actionStatus);
  const path = adminQuery.size ? `${base}?${adminQuery}` : base;
  const advanced = usePagedTableFilter("đơn hàng", admin ? adminOrderFields : orderFields,
    path, loadOrderFilterPage, revision, PAGE_SIZE);
  const orders = advanced.active ? advanced.rows : normalOrders;

  useEffect(() => {
    if (advanced.active) return;
    const request = new AbortController();
    const timeout = setTimeout(() => {
      request.abort();
      setError("Tải đơn hàng quá lâu. Vui lòng thử lại.");
      setLoading(false);
    }, 15000);
    setLoading(true);
    setError("");
    loadOrders(path, PAGE_SIZE, before, request.signal)
      .then(value => { if (!request.signal.aborted) setOrders(value); })
      .catch(error => {
        if (request.signal.aborted) return;
        if (!guest && error instanceof ApiError && error.status === 401) {
          endSession();
          setError("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
        } else {
          setError(message(error));
        }
      })
      .finally(() => {
        clearTimeout(timeout);
        if (!request.signal.aborted) setLoading(false);
      });
    return () => {
      clearTimeout(timeout);
      request.abort();
    };
  }, [advanced.active, before, endSession, guest, path, revision]);

  return (
    <section aria-label={admin ? "Quản lý đơn hàng" : "Đơn hàng của bạn"}>
      {guest && !sessionUnavailable && <GuestOrderNotice />}
      {guest && <GuestOrderLookup />}
      {admin && <h2>Quản lý đơn hàng</h2>}
      {admin && (
        <div className="order-list-actions">
          <label>Trạng thái xử lý
            <select value={actionStatus} onChange={event => { setCursors([]); setActionStatus(event.target.value); }}>
              <option value="">Tất cả</option>
              {Object.entries(orderActionLabels).map(([status, label]) => <option key={status} value={status}>{label}</option>)}
            </select>
          </label>
          <label className="order-issue-filter">
            <input type="checkbox" checked={issues}
              onChange={event => { setCursors([]); setIssues(event.target.checked); }} />
            Chỉ đơn cần xử lý
          </label>
        </div>
      )}
      {advanced.control}
      <div aria-busy={advanced.active ? advanced.loading : loading}>
        {!advanced.active && error && (
          <p className="error" role="alert">{error} <button className="chip" onClick={() => setRevision(n => n + 1)}>Thử lại</button></p>
        )}
        {advanced.active && !orders?.length ? null : !orders ? loading && <p role="status">Đang tải đơn hàng…</p> : !orders.length && actionStatus ? (
          <p role="status">Không có đơn hàng phù hợp bộ lọc.</p>
        ) : !orders.length && guest ? (
          <p>Chưa tìm thấy đơn hàng trên trình duyệt này. Nếu còn mã đơn, bạn có thể chọn “Mở đơn cũ bằng mã”.</p>
        ) : !orders.length ? (
          <p>{issues ? "Không có đơn cần xử lý." : "Chưa có đơn hàng."}{!admin && <> <Link className="textlink" href="/products">Khám phá sản phẩm</Link></>}</p>
        ) : (
          <DashboardTable label={admin ? "Danh sách đơn hàng" : "Đơn hàng của bạn"}
            className={admin ? "admin-order-table" : "dashboard-order-table"} wide={admin}
            columns={["Đơn / ngày đặt", "Sản phẩm", "Trạng thái", "Tổng tiền"]}>
            {orders.slice(0, PAGE_SIZE).map(order => (
              <tr key={order.id} className="dashboard-order" data-status={order.status} role="row">
                <th scope="row" className="dashboard-order-id">
                  <Link className="textlink" href={(guest ? "/guest-order" : base) + "/" + order.id} aria-label={"Xem đơn #" + order.id}>#{order.id}</Link>
                  <small><time dateTime={order.createdAt}>{new Date(order.createdAt).toLocaleDateString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}</time></small>
                </th>
                <td className="dashboard-order-items"><OrderItems items={order.items} preview /></td>
                <td className="dashboard-order-status">
                  <OrderStatusBadge order={order} admin={admin} />
                  {admin && order.actionStatus && order.actionStatus !== "DISPUTE_REVIEW" && <small>{orderActionLabels[order.actionStatus]}</small>}
                  {admin && order.actionStatus === "DISPUTE_REVIEW" && !order.disputeStatus && <small>Có yêu cầu đối chiếu</small>}
                  {order.cancellationReason === "CUSTOMER_UNREACHABLE" && <small>Không liên hệ được người nhận</small>}
                  {order.refundStatus === "PENDING" && <small>Đang hoàn tiền</small>}
                  {order.refundStatus === "REFUNDED" && <small>Đã hoàn tiền</small>}
                  {order.refundStatus === "REVIEW" && <small>Đang đối soát hoàn tiền</small>}
                  {order.deliveryReassigned && order.status === "SHIPPING" && <small>Đã đổi shipper</small>}
                </td>
                <td className="dashboard-number dashboard-order-total">{money(order.total)}</td>
              </tr>
            ))}
          </DashboardTable>
        )}
        {advanced.active ? advanced.pager : (cursors.length > 0 || (orders?.length ?? 0) > PAGE_SIZE) && (
          <nav className="pagination" aria-label="Phân trang đơn hàng">
            <button className="chip" disabled={loading || !cursors.length} onClick={() => setCursors(value => value.slice(0, -1))}>← Trước</button>
            <span>Trang {cursors.length + 1}</span>
            <button className="chip" disabled={loading || !!error || !orders || orders.length <= PAGE_SIZE}
              onClick={() => {
                const lastOrder = orders?.[PAGE_SIZE - 1];
                if (lastOrder) setCursors(value => [...value, String(lastOrder.id)]);
              }}>Sau →</button>
          </nav>
        )}
      </div>
    </section>
  );
}
