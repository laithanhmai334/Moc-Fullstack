"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, message, money } from "@/lib/api";
import type { StaffReport } from "@/types";

const actions = { CONFIRM: "Duyệt đơn", CANCEL: "Hủy đơn", PRICE: "Sửa giá" };
const zone = "Asia/Ho_Chi_Minh";

export function StaffActivity() {
  const [month, setMonth] = useState(() => new Intl.DateTimeFormat("sv-SE",
    { timeZone: zone, year: "numeric", month: "2-digit" }).format(new Date()));
  const [actor, setActor] = useState("0");
  const [page, setPage] = useState(0);
  const [refresh, setRefresh] = useState(0);
  const query = new URLSearchParams({ month, actor, page: String(page) }).toString();
  const [result, setResult] = useState<{ query: string; data?: StaffReport; error?: string }>();
  useEffect(() => {
    if (!month) return;
    const controller = new AbortController();
    const signal = controller.signal;
    void api<StaffReport>("/admin/employees/activity?" + query, { signal })
      .then(data => { if (!signal.aborted) setResult({ query, data }); })
      .catch(error => { if (!signal.aborted) setResult({ query, error: message(error) }); });
    return () => controller.abort();
  }, [query, month, refresh]);
  const current = result?.query === query ? result : undefined;
  const data = current?.data;
  return <>
    <header className="dashboard-heading"><h1>Doanh số & lịch sử thao tác</h1>
      <Link className="chip" href="/admin/employees">Quản lý nhân viên</Link>
    </header>
    <div className="dashboard-toolbar">
      <label>Tháng báo cáo <input type="month" value={month} onChange={e => {
        setMonth(e.target.value); setPage(0); setActor("0");
      }} /></label>
      <button className="chip" onClick={() => { setResult(undefined); setRefresh(n => n + 1); }}>Làm mới</button>
    </div>
    {current?.error && <p role="alert" className="error">{current.error}</p>}
    {!current && <p role="status">{month ? "Đang tải báo cáo…" : "Chọn tháng để xem báo cáo."}</p>}
    {data && <>
      <section className="dashboard-section">
        <h2>Hiệu suất theo người duyệt</h2>
        <p>Đơn được tính vào tháng duyệt theo giờ Việt Nam, kể cả đơn hủy sau đó. Doanh số chỉ tính đơn đã giao và đã thanh toán, gồm phí vận chuyển và trừ tiền hoàn đã ghi nhận qua SePay.</p>
        <DashboardTable label="Hiệu suất bán hàng" columns={["Người duyệt", "Đã duyệt", "Đã giao", "Doanh số"]} wide>
          {data.sales.map(row => <tr key={row.actor}>
            <th scope="row">{row.name} #{row.actor}</th><td>{row.confirmed}</td>
            <td>{row.delivered}</td><td className="dashboard-number">{money(row.revenue)}</td>
          </tr>)}
          {!data.sales.length && <tr><td colSpan={4}>Chưa có dữ liệu nhân viên.</td></tr>}
        </DashboardTable>
      </section>
      <section className="dashboard-section">
        <h2>Lịch sử thao tác</h2>
        <div className="dashboard-toolbar">
          <label>Người thao tác <select value={actor} onChange={e => { setActor(e.target.value); setPage(0); }}>
            <option value="0">Tất cả</option>
            {data.sales.map(row => <option key={row.actor} value={row.actor}>{row.name} #{row.actor}</option>)}
          </select></label>
        </div>
        <DashboardTable label="Lịch sử thao tác" columns={["Giờ Việt Nam", "Người thao tác", "Thao tác", "Chi tiết"]} wide>
          {data.entries.map(row => <tr key={row.id}>
            <td>{new Date(row.at).toLocaleString("vi-VN", { timeZone: zone })}</td>
            <th scope="row">{row.name} #{row.actor}<br />{row.role === "ADMIN" ? "Quản trị viên" : "Nhân viên"}</th>
            <td>{actions[row.action]} {row.action === "PRICE" ? "sản phẩm " : ""}#{row.target}</td>
            <td>{row.detail || "—"}</td>
          </tr>)}
          {!data.entries.length && <tr><td colSpan={4}>Không có thao tác nào trong tháng theo bộ lọc này.</td></tr>}
        </DashboardTable>
        {(page > 0 || data.more) && <div className="dashboard-toolbar">
          <button className="chip" disabled={!page} onClick={() => setPage(page - 1)}>Trang trước</button>
          <span>Trang {page + 1}</span>
          <button className="chip" disabled={!data.more} onClick={() => setPage(page + 1)}>Trang sau</button>
        </div>}
      </section>
    </>}
  </>;
}
