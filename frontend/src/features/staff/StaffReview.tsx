"use client";

import { useState, useEffect } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, message } from "@/lib/api";
import type { StaffExit, StaffSummary } from "@/types";
import { StaffRecord, roleName, statusName } from "./StaffRecord";

export function StaffReview() {
  const [rows, setRows] = useState<StaffSummary[]>();
  const [history, setHistory] = useState<StaffExit[]>();
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState("");
  const [selected, setSelected] = useState<number>();
  const [error, setError] = useState("");
  const [version, setVersion] = useState(0);

  useEffect(() => {
    if (selected) return;
    const request = new AbortController();
    setError("");
    setRows(undefined);
    void api<StaffExit[]>("/admin/staff/exits", { signal: request.signal })
      .then(result => { if (!request.signal.aborted) setHistory(result); })
      .catch(e => { if (!request.signal.aborted) setError(message(e)); });
    void api<StaffSummary[]>("/admin/staff", { signal: request.signal })
      .then(result => { if (!request.signal.aborted) setRows(result); })
      .catch(e => { if (!request.signal.aborted) setError(message(e)); });
    return () => request.abort();
  }, [selected, version]);

  async function endEmployment(row: StaffSummary) {
    if (!window.confirm(`Cho ${row.name} (${row.email}) nghỉ việc ngay? Các ca còn lại chưa chấm vào sẽ bị hủy. Tài khoản sẽ đăng xuất và trở về quyền khách hàng.`)) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await api(`/admin/staff/${row.id}/exit`, { method: "POST" });
      setNotice(`Đã ghi nhận ${row.name} nghỉ việc.`);
      setVersion(v => v + 1);
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  if (selected) return <>
    <button type="button" className="chip" onClick={() => setSelected(undefined)}>← Danh sách hồ sơ</button>
    <StaffRecord key={selected} adminId={selected} />
  </>;
  const matches = rows?.filter(row =>
    (!filter || (filter === "LEAVE" ? row.leaveRequests > 0 : row.status === filter)) &&
    [row.name, row.email, roleName[row.role]].join(" ").toLowerCase().includes(query.trim().toLowerCase()));
  return <>
    <header className="dashboard-heading">
      <h1>Duyệt hồ sơ & ca làm</h1>
      <button type="button" className="chip" onClick={() => setVersion(v => v + 1)}>Tải lại</button>
    </header>
    <div className="dashboard-toolbar">
      <label>Tìm nhân sự<input type="search" placeholder="Tên, email hoặc vai trò" value={query} onChange={e => setQuery(e.target.value)} /></label>
      <label>Trạng thái<select value={filter} onChange={e => setFilter(e.target.value)}>
        <option value="">Tất cả</option>
        {Object.entries(statusName).map(([key, text]) => <option key={key} value={key}>{text}</option>)}
        <option value="LEAVE">Có đơn nghỉ phép</option>
      </select></label>
    </div>
    {notice && <p role="status">{notice}</p>}
    {error && <p className="error" role="alert">{error}</p>}
    <DashboardTable wide label="Hồ sơ nhân sự" columns={["Họ tên", "Vai trò", "Hồ sơ", "Nghỉ phép", "Thao tác"]}>
      {matches?.map(row => <tr key={row.id}>
        <th scope="row">{row.name}<small>{row.email}</small></th>
        <td>{roleName[row.role]}</td>
        <td><span className="badge">{statusName[row.status]}</span></td>
        <td>{row.leaveRequests ? row.leaveRequests + " đơn chờ duyệt" : "—"}</td>
        <td>{row.status !== "MISSING" ? <button className="chip" onClick={() => setSelected(row.id)}>
          {row.status === "PENDING" ? "Xét duyệt" : "Xem chi tiết"}
        </button> : "Chờ khai hồ sơ"}{" "}
          <button type="button" className="chip" disabled={busy} onClick={() => void endEmployment(row)}>Cho nghỉ việc</button>
        </td>
      </tr>)}
      {!matches?.length && !error && <tr><td colSpan={5}>{rows ? "Không có hồ sơ phù hợp." : "Đang tải hồ sơ…"}</td></tr>}
    </DashboardTable>
    <details className="dashboard-section">
      <summary>Lịch sử nghỉ việc (50 lần gần nhất)</summary>
      {history?.length ? <DashboardTable wide label="Lịch sử nghỉ việc" columns={["Họ tên", "Vai trò", "Thời điểm nghỉ", "Người xác nhận"]}>
        {history.map(entry => <tr key={entry.id}>
          <th scope="row">{entry.name}</th>
          <td>{roleName[entry.role]}</td>
          <td>{new Date(entry.endedAt).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}</td>
          <td>{entry.admin}</td>
        </tr>)}
      </DashboardTable> : <p>{history ? "Chưa có nhân sự nghỉ việc." : error || "Đang tải…"}</p>}
    </details>
  </>;
}
