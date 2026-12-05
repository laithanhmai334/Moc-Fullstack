"use client";

import { useEffect, useState } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, message, money, statusLabel } from "@/lib/api";
import type { AdminReport } from "@/types";

const dateFormat = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit" });
function initialRange() {
  const now = new Date();
  return { from: dateFormat.format(new Date(now.getTime() - 29 * 86400000)), to: dateFormat.format(now) };
}

export function AdminReportPanel() {
  const [range, setRange] = useState(initialRange);
  const [filter, setFilter] = useState(range);
  const [report, setReport] = useState<AdminReport>();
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
          <dl className="dashboard-stats">
            <div><dt>Đơn tạo trong kỳ</dt><dd>{report.orders.reduce((sum, row) => sum + row.count, 0)}</dd></div>
            <div><dt>Đơn thanh toán trong kỳ</dt><dd>{report.dailySales.reduce((sum, row) => sum + row.paidOrders, 0)}</dd></div>
            <div><dt>Giá trị thanh toán gộp</dt><dd>{money(report.dailySales.reduce((sum, row) => sum + row.amount, 0))}</dd></div>
          </dl>
          <div className="dashboard-settings">
            <section>
              <h3>Thanh toán theo ngày</h3>
              <p>Tính theo ngày ghi nhận thanh toán tại Việt Nam. Bỏ qua đơn hủy. Giá trị gộp chưa trừ hoàn tiền cũ.</p>
              <DashboardTable label="Thanh toán theo ngày" columns={["Ngày", "Số đơn", "Tổng tiền"]}>
                {report.dailySales.map(row => (
                  <tr key={row.date}>
                    <th scope="row">{row.date.split("-").reverse().join("/")}</th>
                    <td className="dashboard-number">{row.paidOrders}</td><td className="dashboard-number">{money(row.amount)}</td>
                  </tr>
                ))}
                {!report.dailySales.length && <tr><td colSpan={3}>Chưa ghi nhận thanh toán trong kỳ.</td></tr>}
              </DashboardTable>
            </section>
            <section>
              <h3>Trạng thái đơn tạo trong kỳ</h3>
              <DashboardTable label="Trạng thái đơn" columns={["Trạng thái", "Số đơn"]}>
                {report.orders.map(row => <tr key={row.status}><th scope="row">{statusLabel[row.status] ?? row.status}</th><td className="dashboard-number">{row.count}</td></tr>)}
                {!report.orders.length && <tr><td colSpan={2}>Chưa có đơn trong kỳ.</td></tr>}
              </DashboardTable>
            </section>
          </div>
          <h3>Sản phẩm đang bán có tồn từ 0 đến 5</h3>
          <DashboardTable label="Sản phẩm sắp hết" columns={["SKU", "Sản phẩm", "Tồn hiện tại"]}>
            {report.lowStock.map(row => <tr key={row.productId}><th scope="row">{row.sku}</th><td>{row.name}</td><td className="dashboard-number">{row.stock}</td></tr>)}
            {!report.lowStock.length && <tr><td colSpan={3}>Hiện chưa có sản phẩm chạm ngưỡng tồn thấp.</td></tr>}
          </DashboardTable>
        </>
      )}
    </section>
  );
}
