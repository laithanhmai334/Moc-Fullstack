"use client";

import { useEffect, useState, type FormEvent } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { CatalogOption } from "@/types";

import { useLocalTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";

const optionFields: FilterField<CatalogOption>[] = [
  ["Tên", "text", row => row.name],
  ["Trạng thái", "choice", row => row.active, { true: "Đang dùng", false: "Đã ẩn" }],
];
const kinds = [
  ["categories", "Danh mục", 100],
  ["skin-types", "Loại da", 40],
] as const;
type Kind = typeof kinds[number];

function OptionTable({ kind }: { kind: Kind }) {
  const [key, label, max] = kind;
  const path = "/admin/catalog-options/" + key;
  const [rows, setRows] = useState<CatalogOption[]>();
  const advanced = useLocalTableFilter(label, optionFields, rows);
  const [editing, setEditing] = useState<CatalogOption>();
  const [name, setName] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    const request = new AbortController();
    void api<CatalogOption[]>(path, { signal: request.signal }).then(setRows)
      .catch(error => { if (!request.signal.aborted) setError(message(error)); });
    return () => request.abort();
  }, [path]);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const value = name.trim();
    if (!value || busy) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const result = await api<CatalogOption>(editing ? path + "/" + editing.id : path,
        editing ? json("PUT", { name: value, active: editing.active }) : json("POST", { name: value }));
      setRows(current => editing ? current?.map(row => row.id === result.id ? result : row) : [...(current ?? []), result]);
      setEditing(undefined);
      setName("");
      setNotice("Đã lưu “" + result.name + "”.");
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  async function toggle(row: CatalogOption) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await api(path + "/" + row.id, row.active ? { method: "DELETE" } : json("PUT", { name: row.name, active: true }));
      setRows(current => current?.map(item => item.id === row.id ? { ...item, active: !item.active } : item));
      if (editing?.id === row.id) setEditing({ ...editing, active: !row.active });
      setNotice((row.active ? "Đã ẩn “" : "Đã khôi phục “") + row.name + "”.");
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  return (
    <section className="dashboard-detail" aria-label={label}>
      <h3>{label}</h3>
      <form className="dashboard-toolbar" onSubmit={save}>
        <label>{editing ? "Đổi tên" : "Tên mới"}
          <input required value={name} disabled={busy} maxLength={max} onChange={event => setName(event.target.value)} />
        </label>
        <button className="primary" disabled={busy || !name.trim()}>{editing ? "Lưu tên" : "+ Thêm"}</button>
        {editing && <button type="button" className="chip" disabled={busy}
          onClick={() => { setEditing(undefined); setName(""); }}>Thoát sửa</button>}
      </form>
      {error && <p className="error" role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {!rows && !error && <p role="status">Đang tải…</p>}
      {advanced.control}
      {advanced.rows && (
        <DashboardTable label={label} columns={["Tên", "Trạng thái", "Thao tác"]} wide>
          {advanced.rows.map(row => (
            <tr key={row.id}>
              <th scope="row">{row.name}</th><td>{row.active ? "Đang dùng" : "Đã ẩn"}</td>
              <td><div className="dashboard-row-actions">
                <button className="chip" disabled={busy} onClick={() => { setEditing(row); setName(row.name); }}>Sửa</button>
                <button className="chip" disabled={busy} onClick={() => void toggle(row)}>{row.active ? "Ẩn" : "Khôi phục"}</button>
              </div></td>
            </tr>
          ))}
          {!advanced.active && !advanced.rows.length && <tr><td colSpan={3}>Thêm tùy chọn đầu tiên ở trên.</td></tr>}
        </DashboardTable>
      )}
    </section>
  );
}

export function CatalogSettings() {
  return (
    <section className="dashboard-section">
      <h2>Danh mục & loại da</h2>
      <p>Tùy chọn đã ẩn sẽ biến mất khỏi bộ lọc và biểu mẫu mới. Sản phẩm đã gắn vẫn giữ thông tin.</p>
      <div className="dashboard-settings">{kinds.map(kind => <OptionTable key={kind[0]} kind={kind} />)}</div>
    </section>
  );
}
