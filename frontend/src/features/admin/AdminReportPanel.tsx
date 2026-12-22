"use client";

import { useEffect, useState } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, message, money, statusLabel } from "@/lib/api";
import type { AdminReport } from "@/types";

import { useLocalTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";

const dailyFields: FilterField<AdminReport["dailySales"][number]>[] = [
  ["Ngày", "date", row => row.date],
  ["Số đơn", "number", row => row.paidOrders],
  ["Tổng tiền", "number", row => row.amount],
];
const orderFields: FilterField<AdminReport["orders"][number]>[] = [
  ["Trạng thái", "choice", row => row.status, statusLabel],
  ["Số đơn", "number", row => row.count],
];
const stockFields: FilterField<AdminReport["lowStock"][number]>[] = [
  ["SKU", "text", row => row.sku],
  ["Sản phẩm", "text", row => row.name],
  ["Tồn hiện tại", "number", row => row.stock],
];
type SummaryRow = { label: string; value: number; currency?: boolean };
const summaryFields: FilterField<SummaryRow>[] = [
  ["Chỉ tiêu", "text", row => row.label],
  ["Giá trị", "number", row => row.value],
];

const dateFormat = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit" });
function initialRange() {
  const now = new Date();
  return { from: dateFormat.format(new Date(now.getTime() - 29 * 86400000)), to: dateFormat.format(now) };
}

export function AdminReportPanel() {
  const [range, setRange] = useState(initialRange);
  const [filter, setFilter] = useState(range);
  const [report, setReport] = useState<AdminReport>();
  const summaryRows: SummaryRow[] | undefined = report && [
    { label: "Đơn tạo trong kỳ", value: report.orders.reduce((sum, row) => sum + row.count, 0) },
    { label: "Đơn thanh toán trong kỳ", value: report.dailySales.reduce((sum, row) => sum + row.paidOrders, 0) },
    { label: "Giá trị thanh toán gộp", value: report.dailySales.reduce((sum, row) => sum + row.amount, 0), currency: true },
  ];
  const summary = useLocalTableFilter("tổng hợp trong kỳ", summaryFields, summaryRows);
  const daily = useLocalTableFilter("thanh toán theo ngày", dailyFields, report?.dailySales);
  const orders = useLocalTableFilter("trạng thái đơn", orderFields, report?.orders);
  const stock = useLocalTableFilter("sản phẩm sắp hết", stockFields, report?.lowStock);
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    const request = new AbortController();
    setBusy(true);
    setError("");
    const query = new URLSearchParams(filter);
    void api<AdminReport>("/admin/reports?" + query, { signal: request.signal }).then(value => setReport(value))
      .catch(error => { if (!request.signal.aborted) { setError(message(error)); setReport(undefined); } })
      .finally(() => { if (!request.signal.aborted) setBusy(false); });
    return () => request.abort();
  }, [filter]);

  return (
    <section className="dashboard-section">
      <h2>Báo cáo cửa hàng</h2>
      <form className="dashboard-toolbar" onSubmit={event => { event.preventDefault(); setFilter({ ...range }); }}>
        <label>Từ ngày<input type="date" required value={range.from} max={range.to} onChange={event => setRange({ ...range, from: event.target.value })} /></label>
        <label>Đến ngày<input type="date" required value={range.to} min={range.from} onChange={event => setRange({ ...range, to: event.target.value })} /></label>
        <button className="primary" disabled={busy}>Xem báo cáo</button>
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {busy && <p role="status">Đang tải báo cáo…</p>}
      {report && !busy && (
        <>
          {summary.control}
          <DashboardTable label="Tổng hợp trong kỳ" columns={["Chỉ tiêu", "Giá trị"]}>
            {summary.rows?.map(row => <tr key={row.label}>
              <th scope="row">{row.label}</th>
              <td className="dashboard-number">{row.currency ? money(row.value) : row.value}</td>
            </tr>)}
          </DashboardTable>
          <div className="dashboard-settings">
            <section>
              <h3>Thanh toán theo ngày</h3>
              <p>Tính theo ngày ghi nhận thanh toán tại Việt Nam. Bỏ qua đơn hủy. Giá trị gộp chưa trừ hoàn tiền cũ.</p>
              {daily.control}
              <DashboardTable label="Thanh toán theo ngày" columns={["Ngày", "Số đơn", "Tổng tiền"]}>
                {daily.rows?.map(row => (
                  <tr key={row.date}>
                    <th scope="row">{row.date.split("-").reverse().join("/")}</th>
                    <td className="dashboard-number">{row.paidOrders}</td><td className="dashboard-number">{money(row.amount)}</td>
                  </tr>
                ))}
                {!daily.active && !report.dailySales.length && <tr><td colSpan={3}>Chưa ghi nhận thanh toán trong kỳ.</td></tr>}
              </DashboardTable>
            </section>
            <section>
              <h3>Trạng thái đơn tạo trong kỳ</h3>
              {orders.control}
              <DashboardTable label="Trạng thái đơn" columns={["Trạng thái", "Số đơn"]}>
                {orders.rows?.map(row => <tr key={row.status}><th scope="row">{statusLabel[row.status] ?? row.status}</th><td className="dashboard-number">{row.count}</td></tr>)}
                {!orders.active && !report.orders.length && <tr><td colSpan={2}>Chưa có đơn trong kỳ.</td></tr>}
              </DashboardTable>
            </section>
          </div>
          <h3>Sản phẩm đang bán có tồn từ 0 đến 5</h3>
          {stock.control}
          <DashboardTable label="Sản phẩm sắp hết" columns={["SKU", "Sản phẩm", "Tồn hiện tại"]}>
            {stock.rows?.map(row => <tr key={row.productId}><th scope="row">{row.sku}</th><td>{row.name}</td><td className="dashboard-number">{row.stock}</td></tr>)}
            {!stock.active && !report.lowStock.length && <tr><td colSpan={3}>Hiện chưa có sản phẩm chạm ngưỡng tồn thấp.</td></tr>}
          </DashboardTable>
        </>
      )}
    </section>
  );
}
