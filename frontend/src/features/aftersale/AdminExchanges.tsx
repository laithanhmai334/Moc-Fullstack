"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { useDashboardRows } from "@/features/admin/useDashboardRows";
import type { Exchange } from "@/types";
import { adminExchangeListHref } from "./adminExchangeNavigation";
import { ExchangeItems } from "./ExchangeItems";
import { ExchangeStatusLabel, exchangeLabels } from "./ExchangePanel";

const dateFormat = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });

export function AdminExchanges() {
  const router = useRouter();
  const query = useSearchParams();
  const status = query.get("status");
  const filter = status && Object.hasOwn(exchangeLabels, status) ? status : "";
  const requestedPage = Number(query.get("page"));
  const page = Number.isInteger(requestedPage) && requestedPage > 0 && requestedPage <= 10000 ? requestedPage : 0;
  const { rows, more, loading, error, refresh } = useDashboardRows<Exchange>("/admin/exchanges?status=" + filter, page);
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
            {Object.entries(exchangeLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
        <button className="chip" type="button" disabled={loading} onClick={refresh}>Cập nhật</button>
      </div>
      {error && <p className="error" role="alert">{error} <button className="chip" type="button" onClick={refresh}>Thử lại</button></p>}
      {loading && <p role="status">Đang tải yêu cầu…</p>}
      {rows && (
        <DashboardTable label="Yêu cầu đổi hàng" columns={["Yêu cầu / đơn", "Ngày gửi", "Sản phẩm cần đổi", "Trạng thái"]} wide>
          {rows.map(request => (
            <tr key={request.id}>
              <th scope="row">
                <div className="exchange-id-links">
                  <Link href={`/admin/exchanges/${request.id}${detailSuffix}`}
                    aria-label={`Chi tiết đơn đổi hàng #${request.id}`}>#{request.id}</Link>
                  <Link className="exchange-original-order-link" href={`/admin/orders/${request.orderId}`}>Đơn gốc #{request.orderId}</Link>
                </div>
              </th>
              <td>{dateFormat.format(new Date(request.requestedAt))}</td>
              <td><ExchangeItems lines={request.lines} /></td>
              <td><ExchangeStatusLabel status={request.status} /></td>
            </tr>
          ))}
          {!rows.length && <tr><td colSpan={4}>Không có yêu cầu ở trang này.</td></tr>}
        </DashboardTable>
      )}
      <DashboardPager label="Phân trang đổi hàng" page={page} more={more} busy={loading}
        onPage={next => router.replace(adminExchangeListHref(filter, String(next)), { scroll: false })} />
    </section>
  );
}
