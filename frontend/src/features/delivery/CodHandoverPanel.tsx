"use client";

import { useEffect, useId, useState, type FormEvent } from "react";
import { DashboardFacts, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { CodHandover, CodHandoverStatus } from "@/types";
import { formatMoney, formatTime } from "./types";
import styles from "./cod-handover.module.css";

import { useLocalTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";

const labels: Record<CodHandoverStatus, string> = {
  PENDING: "Chưa bàn giao",
  SUBMITTED: "Chờ cửa hàng đối soát",
  DISCREPANCY: "Có chênh lệch",
  RECEIVED: "Cửa hàng đã nhận đủ",
  ADJUSTED: "Đã chốt chênh lệch",
};

const historyFields: FilterField<CodHandover["history"][number]>[] = [
  ["Ngày ghi nhận", "date", row => row.recordedAt],
  ["Trạng thái", "choice", row => row.status, labels],
  ["Số tiền", "number", row => row.amount],
  ["Ghi chú", "text", row => row.note],
];

export function CodHandoverPanel({ orderId, admin = false, onChanged }: {
  orderId: number; admin?: boolean; onChanged?: (status: CodHandoverStatus) => void;
}) {
  const heading = useId();
  const path = admin ? `/admin/orders/${orderId}/cod-handover` : `/shipper/deliveries/${orderId}/cod-handover`;
  const [data, setData] = useState<CodHandover>();
  const history = useLocalTableFilter("lịch sử đối soát COD", historyFields, admin ? data?.history : undefined);
  const [refresh, setRefresh] = useState(0);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [amount, setAmount] = useState("");
  const [note, setNote] = useState("");

  useEffect(() => {
    const request = new AbortController();
    void api<CodHandover>(path, { signal: request.signal }).then(result => {
      if (!request.signal.aborted) setData(result);
    }).catch(error => {
      if (!request.signal.aborted) setError(message(error));
    }).finally(() => {
      if (!request.signal.aborted) setLoading(false);
    });
    return () => request.abort();
  }, [path, refresh]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!data || saving || loading) return;
    setSaving(true);
    setError("");
    try {
      const input = { revision: data.revision, note, ...(admin ? { amount: Number(amount) } : {}) };
      const endpoint = admin && data.status === "DISCREPANCY" ? `${path}/resolve` : path;
      const result = await api<CodHandover>(endpoint, json("POST", input));
      setData(result);
      onChanged?.(result.status);
      setAmount("");
      setNote("");
    } catch (error) {
      setError(message(error));
    } finally {
      setSaving(false);
    }
  }

  const closing = admin && data?.status === "DISCREPANCY";
  const editable = admin ? data?.status === "SUBMITTED" || closing
    : data?.status === "PENDING" || data?.status === "DISCREPANCY";
  const discrepancy = admin && amount !== "" && Number(amount) !== data?.expectedAmount;
  const noteRequired = discrepancy || data?.status === "DISCREPANCY";

  return (
    <section className={styles.panel} aria-labelledby={heading}>
      <header className={styles.header}>
        <h3 id={heading}>Đối soát COD</h3>
        {(error || (data?.status !== "RECEIVED" && data?.status !== "ADJUSTED")) && (
          <button type="button" className={styles.refresh} disabled={saving || loading}
            onClick={() => { setError(""); setLoading(true); setRefresh(value => value + 1); }}>
            Làm mới đối soát COD
          </button>
        )}
      </header>
      {loading && <p role="status">Đang tải đối soát…</p>}
      {error && <p role="alert" className="delivery-error">{error}</p>}
      {data && <>
        {admin ? <div aria-live="polite"><DashboardFacts label="Thông tin đối soát COD">
          <tr><th scope="row">Số tiền phải bàn giao</th><td><strong>{formatMoney(data.expectedAmount)}</strong></td></tr>
          <tr><th scope="row">Trạng thái đối soát</th><td><span className={styles.status} data-status={data.status}>{labels[data.status]}</span></td></tr>
        </DashboardFacts></div> : <dl className={styles.summary} aria-live="polite">
          <div>
            <dt>Số tiền phải bàn giao</dt>
            <dd className={styles.amount}>{formatMoney(data.expectedAmount)}</dd>
          </div>
          <div>
            <dt>Trạng thái đối soát</dt>
            <dd><span className={styles.status} data-status={data.status}>{labels[data.status]}</span></dd>
          </div>
        </dl>}
        {editable && <form className={`delivery-form ${styles.form}`} onSubmit={submit}>
          {admin && !closing && <label>Tổng tiền thực nhận (đồng)
            <input type="number" min={0} max={Number.MAX_SAFE_INTEGER} step={1} required
              disabled={saving || loading} value={amount} onChange={event => setAmount(event.target.value)} />
          </label>}
          <label>{discrepancy ? "Lý do chênh lệch" : data.status === "DISCREPANCY" ? "Cách xử lý chênh lệch" : "Ghi chú"}
            <textarea maxLength={500} required={noteRequired} value={note} disabled={saving || loading}
              onChange={event => setNote(event.target.value)} />
          </label>
          <button type="submit" className={styles.submit} disabled={saving || loading}>
            {saving ? "Đang lưu…" : admin ? (closing ? "Chốt chênh lệch" : discrepancy ? "Ghi nhận chênh lệch" : "Xác nhận thực nhận")
              : data.status === "DISCREPANCY" ? "Gửi lại bàn giao" : "Ghi nhận đã bàn giao"}
          </button>
        </form>}
        {data.history.length > 0 && (admin ? (<>
          {history.control}
          <DashboardTable label="Lịch sử đối soát COD" columns={["Thời điểm", "Trạng thái", "Số tiền", "Ghi chú"]} wide>
            {history.rows?.map(event => <tr key={event.revision}>
              <th scope="row"><time dateTime={event.recordedAt}>{formatTime(event.recordedAt)}</time></th>
              <td>{labels[event.status]}</td>
              <td className="dashboard-number">{formatMoney(event.amount)}</td>
              <td>{event.note || "—"}</td>
            </tr>)}
          </DashboardTable>
        </>) : (
          <div className={styles.history}>
            <h4>Lịch sử đối soát COD</h4>
            <ol aria-label="Lịch sử đối soát COD">
              {data.history.map(event => <li key={event.revision}>
                <div className={styles.historyEntry}>
                  <strong>{labels[event.status]}</strong>
                  <span>{formatMoney(event.amount)}</span>
                </div>
                <time dateTime={event.recordedAt}>{formatTime(event.recordedAt)}</time>
                {event.note && <p>{event.note}</p>}
              </li>)}
            </ol>
          </div>
        ))}
      </>}
    </section>
  );
}
