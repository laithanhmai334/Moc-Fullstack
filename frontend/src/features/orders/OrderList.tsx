"use client";

import Link from "next/link";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import { isLongId } from "@/lib/ids";
import type { Order } from "@/types";
import { OrderStatusBadge } from "./OrderProgress";
import { OrderItems } from "./OrderItems";
import { GuestOrderNotice } from "./GuestOrderNotice";

const PAGE_SIZE = 20;

export function OrderList({ admin = false, guest = false }: { admin?: boolean; guest?: boolean }) {
  const { endSession, sessionUnavailable } = useStore();
  const [issues, setIssues] = useState(false);
  const [cursors, setCursors] = useState<Pick<Order, "id" | "total">[]>([]);
  const [revision, setRevision] = useState(0);
  const [orders, setOrders] = useState<Order[]>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [sort, setSort] = useState("");
  const [filters, setFilters] = useState("");
  const [filterError, setFilterError] = useState("");
  const guestOrderId = guest ? new URLSearchParams(filters).get("orderId") : null;
  const before = cursors.at(-1);
  const base = admin ? "/admin/orders" : guest ? "/guest/orders" : "/orders";

  function applyFilters(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    const params = new URLSearchParams();
    const id = String(fields.get("orderId") ?? "").trim().replace(/^#/, "");
    if (id && !isLongId(id)) {
      setFilterError("Nhập mã đơn hàng hợp lệ.");
      return;
    }
    if (id) params.set("orderId", id);
    const from = String(fields.get("from") ?? "");
    const to = String(fields.get("to") ?? "");
    if (from) params.set("from", from);
    if (to) params.set("to", to);
    if (from && to && from > to) {
      setFilterError("Từ ngày phải trước hoặc trùng với ngày kết thúc.");
      return;
    }
    setFilterError("");
    setCursors([]);
    setFilters(params.toString());
  }

  useEffect(() => {
    const request = new AbortController();
    const timeout = setTimeout(() => {
      request.abort();
      setError("Tải đơn hàng quá lâu. Vui lòng thử lại.");
      setLoading(false);
    }, 15000);
    const params = new URLSearchParams(filters);
    params.set("limit", String(PAGE_SIZE + 1));
    if (sort) params.set("sort", sort);
    if (before) {
      params.set("before", String(before.id));
      if (sort) params.set("beforeTotal", String(before.total));
    }
    if (admin && issues) params.set("issues", "true");
    setLoading(true);
    setError("");
    api<Order[]>(`${base}?${params}`, { signal: request.signal })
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
  }, [admin, base, before, endSession, filters, guest, issues, revision, sort]);

  return (
    <section aria-label={admin ? "Quản lý đơn hàng" : "Đơn hàng của bạn"}>
      {guest && !sessionUnavailable && <GuestOrderNotice returnTo="/orders" />}
      {!admin && (
        <form className="dashboard-toolbar customer-order-filters" aria-label="Tìm đơn hàng"
          onSubmit={applyFilters} onReset={() => { setSort(""); setFilters(""); setFilterError(""); setCursors([]); }}>
          <label>Mã đơn hàng<input name="orderId" type="search" inputMode="numeric" maxLength={20} placeholder="VD: #123" /></label>
          <label>Từ ngày<input name="from" type="date" max="9999-12-31" /></label>
          <label>Đến ngày<input name="to" type="date" max="9999-12-31" /></label>
          <label>Sắp xếp
            <select value={sort} onChange={event => { setSort(event.target.value); setCursors([]); }}>
              <option value="">Mới nhất</option>
              <option value="PRICE_DESC">Giá cao đến thấp</option>
              <option value="PRICE_ASC">Giá thấp đến cao</option>
            </select>
          </label>
          <div className="customer-order-filter-actions">
            <button className="primary" type="submit">Tìm đơn</button>
            <button className="chip" type="reset">Xóa bộ lọc</button>
          </div>
          {filterError && <p className="error" role="alert">{filterError}</p>}
        </form>
      )}
      {admin && <h2>Quản lý đơn hàng</h2>}
      {admin && (
        <div className="order-list-actions">
          <label className="order-issue-filter">
            <input type="checkbox" checked={issues}
              onChange={event => { setCursors([]); setIssues(event.target.checked); }} />
            Chỉ đơn cần xử lý
          </label>
        </div>
      )}
      <div aria-busy={loading}>
        {error && (
          <p className="error" role="alert">{error} <button className="chip" onClick={() => setRevision(n => n + 1)}>Thử lại</button></p>
        )}
        {!orders ? loading && <p role="status">Đang tải đơn hàng…</p> : !orders.length && filters ? (
          <p role="status">Không có đơn hàng phù hợp bộ lọc.
            {guestOrderId && <> <Link className="textlink" href={`/guest-order/${guestOrderId}`}>Mở trực tiếp đơn #{guestOrderId}</Link></>}
          </p>
        ) : !orders.length && guest ? (
          <p>Chưa tìm thấy đơn hàng trên trình duyệt này. Nếu bạn còn mã đơn, hãy nhập ở ô Mã đơn hàng.</p>
        ) : !orders.length ? (
          <p>{issues ? "Không có đơn cần xử lý." : "Chưa có đơn hàng."}{!admin && <> <Link className="textlink" href="/products">Khám phá sản phẩm</Link></>}</p>
        ) : (
          <DashboardTable label={admin ? "Danh sách đơn hàng" : "Đơn hàng của bạn"} className="dashboard-order-table"
            columns={["Đơn / ngày đặt", "Sản phẩm", "Trạng thái", "Tổng tiền"]}>
            {orders.slice(0, PAGE_SIZE).map(order => (
              <tr key={order.id} className="dashboard-order" data-status={order.status} role="row">
                <th scope="row" className="dashboard-order-id">
                  <Link className="textlink" href={(guest ? "/guest-order" : base) + "/" + order.id} aria-label={"Xem đơn #" + order.id}>#{order.id}</Link>
                  <small><time dateTime={order.createdAt}>{new Date(order.createdAt).toLocaleDateString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}</time></small>
                </th>
                <td className="dashboard-order-items"><OrderItems items={order.items} preview /></td>
                <td className="dashboard-order-status">
                  <OrderStatusBadge order={order} />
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
        {(cursors.length > 0 || (orders?.length ?? 0) > PAGE_SIZE) && (
          <nav className="pagination" aria-label="Phân trang đơn hàng">
            <button className="chip" disabled={loading || !cursors.length} onClick={() => setCursors(value => value.slice(0, -1))}>← Trước</button>
            <span>Trang {cursors.length + 1}</span>
            <button className="chip" disabled={loading || !!error || !orders || orders.length <= PAGE_SIZE}
              onClick={() => {
                const lastOrder = orders?.[PAGE_SIZE - 1];
                if (lastOrder) setCursors(value => [...value, { id: lastOrder.id, total: lastOrder.total }]);
              }}>Sau →</button>
          </nav>
        )}
      </div>
    </section>
  );
}
