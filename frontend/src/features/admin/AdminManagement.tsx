"use client";

import Link from "next/link";
import { useState } from "react";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { AdminCustomer, AdminReview } from "@/types";
import { offsetFilterPages, usePagedTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";
import { useDashboardRows } from "./useDashboardRows";

const date = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });

const customersPage = offsetFilterPages<AdminCustomer>(25);
const reviewsPage = offsetFilterPages<AdminReview>(25);
const customerFields: FilterField<AdminCustomer>[] = [
  ["Tên khách hàng", "text", row => row.name],
  ["Email", "text", row => row.email],
  ["Số đơn", "number", row => row.orderCount],
  ["Ngày đặt đơn gần nhất", "date", row => row.lastOrderAt],
  ["Trạng thái", "choice", row => row.enabled, { true: "Hoạt động", false: "Đã khóa" }],
];
const moderationLabels = {
  PENDING: "Đang kiểm duyệt tự động",
  AUTO_APPROVED: "Tự động duyệt",
  FLAGGED: "Nội dung cần kiểm tra",
  CHECK_UNAVAILABLE: "Chưa kiểm tra được",
  STAFF_APPROVED: "Admin đã duyệt",
  STAFF_HIDDEN: "Admin đã ẩn",
};

const reviewFields: FilterField<AdminReview>[] = [
  ["Mã đơn", "number", row => row.orderId],
  ["Sản phẩm", "text", row => row.productName],
  ["Khách hàng", "text", row => row.customerName],
  ["Số sao", "number", row => row.rating],
  ["Nội dung", "text", row => row.content],
  ["Ngày đánh giá", "date", row => row.createdAt],
  ["Hiển thị", "choice", row => row.visible, { true: "Đang hiển thị", false: "Đã ẩn" }],
  ["Kiểm duyệt", "choice", row => row.moderationStatus, moderationLabels],
];

export function AdminCustomers() {
  const [input, setInput] = useState("");
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const path = "/admin/customers?q=" + encodeURIComponent(query);
  const normal = useDashboardRows<AdminCustomer>(path, page);
  const advanced = usePagedTableFilter("khách hàng", customerFields, path, customersPage, normal.revision);
  const rows = advanced.active ? advanced.rows : normal.rows;
  const { more, loading, error, refresh } = normal;
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  async function toggle(customer: AdminCustomer) {
    if (customer.enabled && !window.confirm("Khóa tài khoản " + customer.name + " và kết thúc các phiên đăng nhập?")) return;
    setBusy(true);
    setActionError("");
    setNotice("");
    try {
      await api("/admin/customers/" + customer.id, json("PATCH", { enabled: !customer.enabled }));
      setNotice(customer.enabled ? "Đã khóa tài khoản." : "Đã mở khóa tài khoản.");
      refresh();
    } catch (e) { setActionError(message(e)); }
    finally { setBusy(false); }
  }

  return (
    <section className="dashboard-section">
      <h2>Khách hàng</h2>
      <form className="dashboard-toolbar" onSubmit={event => {
        event.preventDefault(); setPage(0); setQuery(input.trim()); setActionError(""); setNotice("");
      }}>
        <label>Tìm theo tên hoặc email
          <input type="search" value={input} maxLength={100} onChange={event => setInput(event.target.value)} />
        </label>
        <button className="primary" disabled={busy}>Tìm kiếm</button>
      </form>
      {advanced.control}
      {((!advanced.active && error) || actionError) && <p className="error" role="alert">{actionError || error} {!advanced.active && error && <button className="chip" onClick={refresh}>Thử lại</button>}</p>}
      {notice && <p role="status">{notice}</p>}
      {!advanced.active && loading && <p role="status">Đang tải khách hàng…</p>}
      {rows && (
        <DashboardTable label="Khách hàng" columns={["Khách hàng", "Số đơn", "Đơn gần nhất", "Trạng thái", "Thao tác"]} wide>
          {rows.map(customer => (
            <tr key={customer.id}>
              <th scope="row">{customer.name}<small>{customer.email}</small></th>
              <td className="dashboard-number">{customer.orderCount}</td>
              <td>{customer.lastOrderAt ? date.format(new Date(customer.lastOrderAt)) : "Chưa đặt đơn"}</td>
              <td>{customer.enabled ? "Hoạt động" : "Đã khóa"}</td>
              <td><button className="chip" type="button" disabled={busy} onClick={() => void toggle(customer)}>
                {customer.enabled ? "Khóa" : "Mở khóa"}
              </button></td>
            </tr>
          ))}
          {!advanced.active && !rows.length && <tr><td colSpan={5}>Không tìm thấy khách hàng ở trang này.</td></tr>}
        </DashboardTable>
      )}
      {advanced.active ? advanced.pager : <DashboardPager label="Phân trang khách hàng" page={page} more={more} busy={loading || busy} onPage={setPage} />}
    </section>
  );
}

export function AdminReviews({ orderId }: { orderId?: string }) {
  const [filter, setFilter] = useState("all");
  const [page, setPage] = useState(0);
  const query = new URLSearchParams({ filter });
  if (orderId) query.set("orderId", orderId);
  const path = `/admin/reviews?${query}`;
  const normal = useDashboardRows<AdminReview>(path, page);
  const advanced = usePagedTableFilter("đánh giá", reviewFields, path, reviewsPage, normal.revision);
  const rows = advanced.active ? advanced.rows : normal.rows;
  const { more, loading, error, refresh } = normal;
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  async function toggle(review: AdminReview) {
    setBusy(true);
    setActionError("");
    setNotice("");
    try {
      await api("/admin/reviews/" + review.orderId + "/" + review.productId, json("PATCH", { visible: !review.visible }));
      setNotice(review.visible ? "Đã ẩn đánh giá trên trang sản phẩm." : "Đã hiển thị lại đánh giá.");
      refresh();
    } catch (e) { setActionError(message(e)); }
    finally { setBusy(false); }
  }

  return (
    <section className="dashboard-section">
      <h2>Đánh giá sản phẩm</h2>
      {orderId && <p>Đánh giá của đơn #{orderId} · <Link className="textlink" href="/admin?tab=reviews">Xem tất cả</Link></p>}
      <div className="dashboard-toolbar">
        <label>Trạng thái
          <select value={filter} disabled={busy} onChange={event => { setFilter(event.target.value); setPage(0); }}>
            <option value="all">Tất cả</option>
            <option value="visible">Đang hiển thị</option>
            <option value="pending">Đang kiểm duyệt tự động</option>
            <option value="flagged">Nội dung cần kiểm tra</option>
            <option value="unchecked">Chưa kiểm tra được</option>
            <option value="hidden">Đã ẩn</option>
          </select>
        </label>
      </div>
      {advanced.control}
      {((!advanced.active && error) || actionError) && <p className="error" role="alert">{actionError || error} {!advanced.active && error && <button className="chip" onClick={refresh}>Thử lại</button>}</p>}
      {notice && <p role="status">{notice}</p>}
      {!advanced.active && loading && <p role="status">Đang tải đánh giá…</p>}
      {rows && (
        <DashboardTable label="Đánh giá sản phẩm" columns={["Sản phẩm / đơn", "Khách hàng", "Đánh giá", "Hiển thị", "Thao tác"]} wide>
          {rows.map(review => (
            <tr key={review.orderId + "-" + review.productId}>
              <th scope="row">{review.productName ?? "Sản phẩm #" + review.productId}
                <small><Link className="textlink" href={"/admin/orders/" + review.orderId}>Đơn #{review.orderId}</Link></small></th>
              <td>{review.customerName}<small>{date.format(new Date(review.createdAt))}</small></td>
              <td className="dashboard-review"><strong>{review.rating}/5 sao</strong><p>{review.content}</p></td>
              <td>{review.visible ? "Có" : "Đã ẩn"}
                {review.moderationStatus && <small>{moderationLabels[review.moderationStatus]}</small>}
              </td>
              <td><button className="chip" type="button" disabled={busy} onClick={() => void toggle(review)}>
                {review.visible ? "Ẩn" : "Khôi phục"}
              </button></td>
            </tr>
          ))}
          {!advanced.active && !rows.length && <tr><td colSpan={5}>Chưa có đánh giá ở trang này.</td></tr>}
        </DashboardTable>
      )}
      {advanced.active ? advanced.pager : <DashboardPager label="Phân trang đánh giá" page={page} more={more} busy={busy || loading} onPage={setPage} />}
    </section>
  );
}
