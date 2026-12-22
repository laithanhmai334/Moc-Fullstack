"use client";

import { useEffect, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";
import { formatDeliveryDate } from "./types";
import { ReplacementEta } from "@/features/aftersale/ReplacementEta";
import type { Exchange, ShipperOptions } from "@/types";
import "./delivery.css";

export function ShipperAssignment<T>({
  path, schedule, initialShipperId, excludedShipperId, shipperListVersion, onAssigned, onClose,
}: {
  path: string;
  initialShipperId?: number | null;
  excludedShipperId?: number | null;
  shipperListVersion?: number;
  schedule?: {
    kind: "pickup" | "delivery";
    date?: string | null;
    earliestDate: string;
    shipperId?: number | null;
    defaultEta?: Exchange["replacementDefaultEta"];
  };
  onAssigned: (result: T) => void;
  onClose?: () => void;
}) {
  const [query, setQuery] = useState("");
  const [search, setSearch] = useState({ value: "" });
  const [options, setOptions] = useState<ShipperOptions>();
  const [shipperId, setShipperId] = useState((schedule?.shipperId ?? initialShipperId)?.toString() ?? "");
  const [date, setDate] = useState(schedule?.date ?? schedule?.defaultEta?.promisedDate ?? schedule?.earliestDate ?? "");
  const [customDate, setCustomDate] = useState(false);
  const [reason, setReason] = useState("");
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const shippers = options?.shippers.filter(shipper => shipper.id !== excludedShipperId) ?? [];
  const selectedShipper = shippers.find(s => String(s.id) === shipperId && !s.codBlocked);
  const selectable = !!selectedShipper;
  const useDefaultEta = !!schedule?.defaultEta && !customDate;
  const revising = schedule?.kind === "delivery" && !!schedule.date && date !== schedule.date;
  const minDate = schedule?.kind === "delivery" && date === schedule.date && date < schedule.earliestDate
    ? date : schedule?.earliestDate;

  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setError("");
    setOptions(undefined);
    const params = new URLSearchParams({ q: search.value });
    if (date && !useDefaultEta) params.set("date", date);
    void api<ShipperOptions>(`${path}/candidates?${params}`, { signal: request.signal })
      .then(result => { if (!request.signal.aborted) setOptions(result); })
      .catch(error => { if (!request.signal.aborted) setError(message(error)); })
      .finally(() => { if (!request.signal.aborted) setLoading(false); });
    return () => request.abort();
  }, [search, path, date, useDefaultEta, shipperListVersion]);

  async function assign(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (loading || saving || !selectable) return;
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
      {options && <p>Chỉ hiện shipper đã duyệt và có ca mỗi ngày từ {formatDeliveryDate(options.from)} đến {formatDeliveryDate(options.to)}.</p>}
      {!loading && !error && !shippers.length && (
        <p className="delivery-warning" role="status">Chưa tìm thấy shipper đủ ca trong khoảng giao này.</p>
      )}
      {shippers.some(s => s.codBlocked) && (
        <p className="delivery-warning">Shipper đã quá hạn hoặc đạt hạn mức COD sẽ tạm ngưng nhận đơn COD mới.</p>
      )}
      <form className="dashboard-toolbar" onSubmit={assign}>
        <label>Shipper
          <select required value={selectable ? shipperId : ""} disabled={loading || saving}
            onChange={event => setShipperId(event.target.value)}>
            <option value="">{shippers.length ? "Chọn shipper" : "No Selection"}</option>
            {shippers.map(shipper => <option key={shipper.id} value={shipper.id} disabled={shipper.codBlocked}>
              {shipper.name} · {shipper.codBlocked ? "Tạm ngưng nhận COD" : shipper.email + " · " + shipper.hours}
            </option>)}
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
          disabled={loading || saving || !selectable ||
            (!!schedule && !useDefaultEta && !date) || (revising && !reason.trim())}>
          {saving ? "Đang phân công…" : "Lưu phân công"}
        </button>
        {onClose && <button className={schedule ? "exchange-button" : "chip"} type="button" disabled={saving} onClick={onClose}>Đóng</button>}
      </form>
      {selectedShipper && <p>Ca rảnh · {selectedShipper.hours}</p>}
      {loading && <p role="status">Đang tải danh sách shipper…</p>}
      {error && <p className="error" role="alert">{error}</p>}
    </div>
  );
}

