"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { useLocalTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import { deliveryRequest } from "./api";
import { AdminCodLimits } from "./CodLimits";
import type { DeliveryUser } from "./types";
import { useStore } from "@/providers/StoreProvider";
import "./delivery.css";

const userFields: FilterField<DeliveryUser>[] = [
  ["Tên tài khoản", "text", row => row.name],
  ["Email", "text", row => row.email],
  ["Vai trò", "choice", row => row.role, { SHIPPER: "Shipper", CUSTOMER: "Khách hàng" }],
];

export function AdminDeliveryPage() {
  const { user: actor } = useStore();
  const [users, setUsers] = useState<DeliveryUser[]>([]);
  const [query, setQuery] = useState("");
  const [busy, setBusy] = useState(false);
  const [accountsLoading, setAccountsLoading] = useState(true);
  const [accountError, setAccountError] = useState("");
  const [notice, setNotice] = useState("");
  const userFilter = useLocalTableFilter("tài khoản shipper", userFields, users);

  useEffect(() => {
    const request = new AbortController();
    void deliveryRequest<DeliveryUser[]>("/admin/delivery/users?shippersOnly=true", { signal: request.signal })
      .then(result => { if (!request.signal.aborted) setUsers(result); })
      .catch(e => { if (!request.signal.aborted) setAccountError((e as Error).message); })
      .finally(() => { if (!request.signal.aborted) setAccountsLoading(false); });
    return () => request.abort();
  }, []);
  async function search(event: FormEvent) {
    event.preventDefault(); setBusy(true); setAccountError("");
    const term = query.trim();
    const params = term ? `q=${encodeURIComponent(term)}` : "shippersOnly=true";
    try { setUsers(await deliveryRequest<DeliveryUser[]>(`/admin/delivery/users?${params}`)); }
    catch (e) { setAccountError((e as Error).message); }
    finally { setBusy(false); }
  }
  async function promote(user: DeliveryUser) {
    setBusy(true); setAccountError(""); setNotice("");
    try {
      await deliveryRequest(`/admin/delivery/users/${user.id}/shipper`, { method: "PATCH" });
      setUsers(current => current.map(item => item.id === user.id ? { ...item, role: "SHIPPER" } : item));
      setNotice(`Đã cấp vai trò shipper cho ${user.name}. Tài khoản cần gửi hồ sơ để duyệt.`);
    } catch (e) { setAccountError((e as Error).message); }
    finally { setBusy(false); }
  }
  return <div className="delivery-page admin-delivery-page">
    <header className="dashboard-heading"><h1>Quản lý shipper</h1>
      {actor?.role === "ADMIN" && <Link href="/admin/staff" className="chip">Duyệt hồ sơ & ca làm</Link>}
    </header>
    {notice && <p role="status">{notice}</p>}
    {actor?.role === "ADMIN" && <AdminCodLimits users={users} />}
    <section className="dashboard-section" aria-labelledby="shipper-accounts">
      <h2 id="shipper-accounts">Tài khoản shipper</h2>
      <form className="dashboard-toolbar" onSubmit={search}>
        <label>Tìm theo tên hoặc email<input value={query} maxLength={100} onChange={event => setQuery(event.target.value)} /></label>
        <button disabled={busy || accountsLoading}>Tìm tài khoản</button>
      </form>
      {accountError && <p role="alert" className="delivery-error">{accountError}</p>}
      {userFilter.control}
      <DashboardTable label="Danh sách tài khoản shipper" columns={["Họ tên", "Email", "Vai trò", "Thao tác"]} wide>
        {userFilter.rows?.map(user => <tr key={user.id}>
          <th scope="row">{user.name}</th><td>{user.email}</td>
          <td><span className="badge">{user.role === "SHIPPER" ? "Shipper" : "Khách hàng"}</span></td>
          <td>{actor?.role === "ADMIN" && user.role === "CUSTOMER" ? <button className="delivery-secondary" type="button" disabled={busy}
            onClick={() => void promote(user)}>Cấp vai trò shipper</button> : "—"}</td>
        </tr>)}
        {!userFilter.rows?.length && <tr><td colSpan={4}>{accountsLoading ? "Đang tải tài khoản…" : "Không có tài khoản phù hợp."}</td></tr>}
      </DashboardTable>
      {users.length === 50 && <small>Đang hiển thị 50 kết quả. Tìm theo email để thu hẹp danh sách.</small>}
    </section>
  </div>;
}
