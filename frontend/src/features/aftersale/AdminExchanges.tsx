"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { offsetFilterPages, usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import { useDashboardRows } from "@/features/admin/useDashboardRows";
import type { Exchange } from "@/types";
import { adminExchangeListHref } from "./adminExchangeNavigation";
import { ExchangeItems } from "./ExchangeItems";
import { ExchangeStatusLabel, exchangeLabels } from "./ExchangePanel";
import { orderActionLabels } from "@/features/orders/OrderProgress";

const dateFormat = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });
const dateTime = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short", timeStyle: "short" });
const filters = { ...exchangeLabels, AWAITING_INSPECTION: "Chờ kiểm tra hàng hoàn",
  PICKUP_ASSIGNMENT: orderActionLabels.PICKUP_ASSIGNMENT, AWAITING_RETURN_TO_CUSTOMER: "Chờ trả hàng gốc cho khách",
  PICKUP_FAILED: "Lấy hàng thất bại", REPLACEMENT_FAILED: "Giao hàng thay thế thất bại" };
const columns = ["Mã yêu cầu", "Đơn gốc", "Ngày gửi", "Sản phẩm cần đổi", "Trạng thái", "Lấy hàng trả"];

const exchangePage = offsetFilterPages<Exchange>(25);
function exchangeWorkStatus(row: Exchange): keyof typeof filters {
  if (row.rejectedReturnStatus === "AWAITING_RETURN_TO_CUSTOMER") return row.rejectedReturnStatus;
  if (row.status === "APPROVED") {
    if (row.pickupFailureNote) return "PICKUP_FAILED";
    if (row.replacementFailureNote) return "REPLACEMENT_FAILED";
    if (row.returnPickedUpAt && !row.returnInspectedAt) return "AWAITING_INSPECTION";
    if (!row.returnPickedUpAt && !row.returnShipperId) return "PICKUP_ASSIGNMENT";
  }
  return row.status;
}
const exchangeFields: FilterField<Exchange>[] = [
  ["Mã yêu cầu", "number", row => row.id],
  ["Mã đơn gốc", "number", row => row.orderId],
  ["Ngày gửi", "date", row => row.requestedAt],
  ["Sản phẩm cần đổi", "text", row => row.lines.map(line => line.productName)],
  ["Trạng thái", "choice", exchangeWorkStatus, filters],
  ["Ngày lấy hàng trả", "date", row => row.returnPickedUpAt],
  ["Shipper lấy hàng trả", "text", row => row.returnShipperName],
];

export function AdminExchanges() {
  const router = useRouter();
  const query = useSearchParams();
  const status = query.get("status");
  const filter = status && Object.hasOwn(filters, status) ? status : "";
  const requestedPage = Number(query.get("page"));
  const page = Number.isInteger(requestedPage) && requestedPage > 0 && requestedPage <= 10000 ? requestedPage : 0;
  const path = "/admin/exchanges?status=" + filter;
  const normal = useDashboardRows<Exchange>(path, page);
  const advanced = usePagedTableFilter("yêu cầu đổi hàng", exchangeFields, path, exchangePage, normal.revision);
  const rows = advanced.active ? advanced.rows : normal.rows;
  const { loading, error, refresh, more } = normal;
  const detailQuery = new URLSearchParams();
  if (filter) detailQuery.set("status", filter);
  if (page) detailQuery.set("page", String(page));
  const detailSuffix = detailQuery.size ? "?" + detailQuery.toString() : "";

  return (
    <section className="dashboard-section">
      <h2>Yêu cầu đổi hàng</h2>
      <div className="dashboard-toolbar">
        <label>Trạng thái
          <select value={filter} onChange={event => router.replace(adminExchangeListHref(event.target.value), { scroll: false })}>
            <option value="">Tất cả</option>
            {Object.entries(filters).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <button className="chip" type="button" disabled={loading} onClick={refresh}>Cập nhật</button>
      </div>
      {advanced.control}
      {!advanced.active && error && <p className="error" role="alert">{error} <button className="chip" type="button" onClick={refresh}>Thử lại</button></p>}
      {!advanced.active && loading && <p role="status">Đang tải yêu cầu…</p>}
      {rows && (
        <DashboardTable label="Yêu cầu đổi hàng" className="admin-exchange-table" columns={columns} wide>
          {rows.map(request => (
            <tr key={request.id}>
              <th scope="row">
                <Link href={`/admin/exchanges/${request.id}${detailSuffix}`}
                  aria-label={`Chi tiết đơn đổi hàng #${request.id}`}>#{request.id}</Link>
              </th>
              <td><Link href={`/admin/orders/${request.orderId}`} aria-label={`Đơn gốc #${request.orderId}`}>#{request.orderId}</Link></td>
              <td><time dateTime={request.requestedAt}>{dateFormat.format(new Date(request.requestedAt))}</time></td>
              <td><ExchangeItems lines={request.lines} /></td>
              <td>
                {exchangeWorkStatus(request) === request.status
                  ? <ExchangeStatusLabel status={request.status} /> : filters[exchangeWorkStatus(request)]}
              </td>
              <td>
                {request.returnPickedUpAt
                  ? <time dateTime={request.returnPickedUpAt}>{dateTime.format(new Date(request.returnPickedUpAt))}</time>
                  : request.returnShipperName ? "Đã phân công" : "—"}
                {request.returnShipperName && <small>{request.returnShipperName}</small>}
              </td>
            </tr>
          ))}
          {!advanced.active && !rows.length && <tr><td colSpan={columns.length}>Không có yêu cầu ở trang này.</td></tr>}
        </DashboardTable>
      )}
      {advanced.active ? advanced.pager : <DashboardPager label="Phân trang đổi hàng" page={page} more={more} busy={loading}
        onPage={next => router.replace(adminExchangeListHref(filter, String(next)), { scroll: false })} />}
    </section>
  );
}
