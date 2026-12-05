"use client";

import { useEffect, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";
import { ReplacementEta } from "@/features/aftersale/ReplacementEta";
import type { Exchange } from "@/types";
import type { DeliveryUser } from "./types";
import "./delivery.css";

export function ShipperAssignment<T>({ path, schedule, excludedShipperId, onAssigned, onClose }: {
  path: string;
  excludedShipperId?: number | null;
  schedule?: {
    kind: "pickup" | "delivery";
    date?: string | null;
    earliestDate: string;
    shipperId?: number | null;
    defaultEta?: Exchange["replacementDefaultEta"];
  };
  onAssigned: (result: T) => void;
  onClose: () => void;
}) {
  const [query, setQuery] = useState("");
  const [search, setSearch] = useState({ value: "" });
  const [shippers, setShippers] = useState<DeliveryUser[]>([]);
  const [shipperId, setShipperId] = useState(schedule?.shipperId?.toString() ?? "");
  const [date, setDate] = useState(schedule?.date ?? schedule?.defaultEta?.promisedDate ?? schedule?.earliestDate ?? "");
  const [customDate, setCustomDate] = useState(false);
  const [reason, setReason] = useState("");
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const useDefaultEta = !!schedule?.defaultEta && !customDate;
  const revising = schedule?.kind === "delivery" && !!schedule.date && date !== schedule.date;
  const minDate = schedule?.kind === "delivery" && date === schedule.date && date < schedule.earliestDate
    ? date : schedule?.earliestDate;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError("");
    void api<DeliveryUser[]>(`/admin/delivery/users?q=${encodeURIComponent(search.value)}`, { signal: request.signal })
      .then(users => {
        if (!request.signal.aborted) setShippers(users.filter(user =>
          user.role === "SHIPPER" && user.id !== excludedShipperId));
      })
      .catch(error => { if (!request.signal.aborted) setError(message(error)); })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [search, excludedShipperId]);

  async function assign(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (loading || saving || !shippers.some(shipper => String(shipper.id) === shipperId)) return;
    setSaving(true);
    setError("");
    try {
      onAssigned(await api<T>(path, json("PUT", {
        shipperId: Number(shipperId),
        ...(schedule?.kind === "pickup" && { pickupDate: date }),
        ...(schedule?.kind === "delivery" && !useDefaultEta && { date, reason: revising ? reason.trim() : undefined }),
      })));
    } catch (error) {
      setError(message(error));
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className={schedule ? "order-assignment exchange-assignment" : "order-assignment"}>
      <form className="dashboard-toolbar" onSubmit={event => {
        event.preventDefault();
        setShipperId("");
        setSearch({ value: query.trim() });
      }}>
        <label>Tìm shipper
          <input type="search" value={query} maxLength={100} disabled={saving}
            onChange={event => setQuery(event.target.value)} placeholder="Tên hoặc email" />
        </label>
        <button className={schedule ? "exchange-button" : "chip"} disabled={saving}>Tìm</button>
      </form>
      {schedule?.defaultEta && useDefaultEta && <ReplacementEta {...schedule.defaultEta} />}
      <form className="dashboard-toolbar" onSubmit={assign}>
        <label>Shipper
          <select required value={shipperId} disabled={loading || saving || !shippers.length}
            onChange={event => setShipperId(event.target.value)}>
            <option value="">Chọn shipper</option>
            {shipperId && !shippers.some(shipper => String(shipper.id) === shipperId) &&
              <option value={shipperId} disabled>Shipper đang phụ trách</option>}
            {shippers.map(shipper => <option key={shipper.id} value={shipper.id}>{shipper.name} · {shipper.email}</option>)}
          </select>
        </label>
        {schedule?.defaultEta && <label className="exchange-custom-eta">
          <input type="checkbox" checked={customDate} disabled={saving} onChange={event => setCustomDate(event.target.checked)} />
          Chọn ngày giao khác
        </label>}
        {schedule && !useDefaultEta && <label>{schedule.kind === "pickup" ? "Lấy hàng từ ngày" : "Ngày giao dự kiến"}
          <input type="date" required min={minDate} value={date} disabled={saving}
            onChange={event => setDate(event.target.value)} />
        </label>}
        {revising && <label>Lý do đổi lịch
          <input required maxLength={500} value={reason} disabled={saving} onChange={event => setReason(event.target.value)} />
        </label>}
        <button className={schedule ? "exchange-button exchange-button-primary" : "primary"}
          disabled={loading || saving || !shippers.some(shipper => String(shipper.id) === shipperId) ||
            (!!schedule && !useDefaultEta && !date) || (revising && !reason.trim())}>
          {saving ? "Đang phân công…" : "Lưu phân công"}
        </button>
        <button className={schedule ? "exchange-button" : "chip"} type="button" disabled={saving} onClick={onClose}>Đóng</button>
      </form>
      {loading && <p role="status">Đang tải danh sách shipper…</p>}
      {!loading && !error && !shippers.length && <p role="status">Chưa tìm thấy tài khoản shipper.</p>}
      {error && <p className="error" role="alert">{error}</p>}
    </div>
  );
}

