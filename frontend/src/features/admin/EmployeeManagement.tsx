"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { useLocalTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";
import "@/features/delivery/delivery.css";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";

import type { EmployeeAccount, EmployeeCandidate } from "@/types";

const statusName = { MISSING: "Chưa khai hồ sơ", PENDING: "Chờ duyệt", APPROVED: "Đã duyệt", RETURNED: "Cần bổ sung" };
const base = "/admin/employees";
const fields: FilterField<EmployeeAccount>[] = [
  ["Họ tên", "text", row => row.name],
  ["Email", "text", row => row.email],
  ["Chức vụ", "text", row => row.position],
  ["Hồ sơ", "choice", row => row.status, statusName],
];

export function EmployeeManagement() {
  const [employees, setEmployees] = useState<EmployeeAccount[]>();
  const [search, setSearch] = useState("");
  const [term, setTerm] = useState("");
  const accounts = useLocalTableFilter("tài khoản nhân viên", fields, employees);
  const rows = accounts.rows?.filter(row => !term || row.name.toLowerCase().includes(term) || row.email.toLowerCase().includes(term));
  const [problem, setProblem] = useState("");
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [customers, setCustomers] = useState<EmployeeCandidate[]>();
  const [customerError, setCustomerError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    const timer = setTimeout(() => {
      void api<EmployeeCandidate[]>(`${base}/customers?q=${encodeURIComponent(query.trim())}&page=${page}`, { signal })
        .then(rows => {
          if (signal.aborted) return;
          if (!rows.length && page) setPage(page - 1);
          else setCustomers(rows);
        })
        .catch(error => { if (!signal.aborted) setCustomerError(message(error)); });
    }, 250);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [query, page, revision]);

  useEffect(() => {
    const controller = new AbortController();
    const signal = controller.signal;
    void api<EmployeeAccount[]>(base, { signal }).then(setEmployees)
      .catch(error => { if (!signal.aborted) setProblem(message(error)); });
    return () => controller.abort();
  }, [revision]);

  async function update(path: string, request: RequestInit, success: string) {
    setNotice(""); setBusy(true);
    setProblem("");
    try {
      await api(path, request);
      setRevision(current => current + 1);
      setCustomers(undefined);
      setCustomerError("");
      setNotice(success);
    } catch (error) { setProblem(message(error)); }
    finally { setBusy(false); }
  }

  return <div className="delivery-page admin-delivery-page">
    <header className="dashboard-heading"><h1>Quản lý nhân viên</h1>
      <Link href="/admin/employees?view=activity" className="chip">Doanh số & lịch sử thao tác</Link>
      <Link href="/admin/staff" className="chip">Duyệt hồ sơ & ca làm</Link>
    </header>
    {notice && <p role="status">{notice}</p>}
    {problem && <p role="alert" className="delivery-error">{problem}</p>}
    <section className="dashboard-section" aria-labelledby="employee-accounts">
      <h2 id="employee-accounts">Tài khoản nhân viên</h2>
      <p>Nhân viên cần đăng nhập, khai hồ sơ và được duyệt trước khi làm việc.</p>
      <form className="dashboard-toolbar" onSubmit={event => {
        event.preventDefault();
        setTerm(search.trim().toLowerCase());
      }}>
        <label>Tìm theo tên hoặc email<input type="search" maxLength={254} value={search}
          onChange={event => { setSearch(event.target.value); if (!event.target.value.trim()) setTerm(""); }} /></label>
        <button disabled={!employees}>Tìm tài khoản</button>
      </form>
      {accounts.control}
      <DashboardTable label="Danh sách tài khoản nhân viên" columns={["Họ tên", "Email", "Chức vụ", "Hồ sơ", "CCCD (4 số cuối)", "Thao tác"]} wide>
        {rows?.map(employee => <tr key={employee.id}>
          <th scope="row">{employee.name} <small>#{employee.id}</small>{employee.enabled === false && " · Đã khóa"}</th>
          <td>{employee.email}</td>
          <td>{employee.position || "—"}</td>
          <td><span className="badge">{employee.status ? statusName[employee.status] : "—"}</span></td>
          <td>{employee.citizenIdLast4 ? `•••• •••• ${employee.citizenIdLast4}` : "—"}</td>
          <td><button className="delivery-secondary" style={{ background: "#fff1f0", color: "#a22323", borderColor: "#f4baba" }}
            disabled={busy} onClick={() => {
              if (window.confirm(`Hủy việc của ${employee.name} (#${employee.id}) ngay? Các ca chưa chấm vào còn lại sẽ bị hủy. Nhân viên sẽ đăng xuất và trở về quyền khách hàng.`)) {
                void update(`${base}/${employee.id}`, { method: "DELETE" }, `Đã hủy việc của ${employee.name}.`);
              }
            }}>Hủy việc</button></td>
        </tr>)}
        {!rows?.length && <tr><td colSpan={6}>{employees ? "Không có tài khoản phù hợp." : problem || "Đang tải tài khoản…"}</td></tr>}
      </DashboardTable>
    </section>
    <section className="dashboard-section" aria-labelledby="employee-grant">
      <h2 id="employee-grant">Cấp vai trò nhân viên</h2>
      <div className="dashboard-toolbar">
        <label>Tìm khách hàng <input type="search" placeholder="Họ tên hoặc email" maxLength={254} value={query}
          onChange={event => {
            setCustomers(undefined); setCustomerError(""); setPage(0); setQuery(event.target.value);
          }} /></label>
      </div>
      <DashboardTable label="Khách hàng đang hoạt động" columns={["Khách hàng", "Email", "Mã tài khoản", "Thao tác"]} wide>
        {customers?.slice(0, 25).map(customer => <tr key={customer.id}>
          <th scope="row">{customer.name}</th>
          <td>{customer.email}</td>
          <td>#{customer.id}</td>
          <td><button className="delivery-secondary" disabled={busy} onClick={() => {
            if (window.confirm(`Cấp vai trò nhân viên cho ${customer.name} (${customer.email})? Tài khoản sẽ cần đăng nhập lại.`)) {
              void update(base, json("POST", { email: customer.email }), `Đã cấp vai trò nhân viên cho ${customer.name}.`);
            }
          }}>Cấp vai trò nhân viên</button></td>
        </tr>)}
        {!customers?.length && <tr><td colSpan={4}>{customerError || (customers ? "Không tìm thấy khách hàng phù hợp." : "Đang tải khách hàng…")}</td></tr>}
      </DashboardTable>
      <DashboardPager label="Danh sách khách hàng" page={page} more={(customers?.length ?? 0) > 25}
        busy={busy} onPage={next => { setCustomers(undefined); setCustomerError(""); setPage(next); }} />
    </section>
  </div>;
}
