"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";
import type { CodLimitStatus, CodOverview, CodPolicy } from "@/types";
import { formatMoney, type DeliveryUser } from "./types";
import styles from "./cod-limits.module.css";

const path = "/admin/cod-limits";
const fields: [keyof CodPolicy, string][] = [
  ["limitHours", "Hạn bàn giao (giờ)"],
  ["limitAmount", "Hạn mức COD (đồng)"],
  ["remindHours", "Nhắc shipper sau (giờ)"],
  ["warnHours", "Cảnh báo cả hai sau (giờ)"],
  ["warnAmount", "Cảnh báo tiền từ (đồng)"],
  ["escalateHours", "Báo vi phạm sau (giờ)"],
  ["reviewHours", "Admin xác nhận (giờ làm việc)"],
  ["discrepancyHours", "Xử lý chênh lệch (giờ)"],
];

function reason(s: CodLimitStatus) {
  if (s.timeBlocked && s.amountBlocked) return "Quá hạn bàn giao và đạt hạn mức tiền";
  if (s.timeBlocked) return "Quá hạn bàn giao";
  if (s.amountBlocked) return "Đạt hạn mức tiền";
  if (s.balance >= s.policy.warnAmount) return "Sắp đạt hạn mức tiền";
  if (s.oldestMinutes >= s.policy.warnHours * 60) return "Sắp đến hạn bàn giao";
  if (s.oldestMinutes >= s.policy.remindHours * 60) return "Đến giờ nhắc bàn giao";
  return "";
}

function Balance({ state, admin = false }: { state: CodLimitStatus; admin?: boolean }) {
  const blocked = state.timeBlocked || state.amountBlocked;
  const warning = reason(state);
  const orderPath = admin ? "/admin/orders/" : "/shipper/deliveries/";
  return <div className={styles.balance} data-alert={blocked ? "blocked" : warning ? "warn" : undefined}>
    {admin && <strong>{state.name} · #{state.shipperId}{state.custom && " · Mức riêng"}</strong>}
    {warning && <strong>{warning}{blocked && " · Tạm ngưng nhận đơn COD mới"}</strong>}
    <div className={styles.line}>
      <span>Chưa đối soát <b>{formatMoney(state.balance)}</b> / {formatMoney(state.policy.limitAmount)}</span>
      {!!state.awaiting && <span>Trong đó chờ admin xác nhận <b>{formatMoney(state.awaiting)}</b></span>}
      {state.orderId && <Link href={orderPath + state.orderId}>
        Đơn #{state.orderId} · {Math.floor(state.oldestMinutes / 60)} giờ {state.oldestMinutes % 60} phút / {state.policy.limitHours} giờ
      </Link>}
    </div>
    {!admin && blocked && <span>Vẫn có thể giao đơn đã thanh toán và hoàn tất đơn đang giao.</span>}
    {!admin && !!state.awaiting && <small>Đơn chờ xác nhận được dừng tính giờ và vẫn tính vào hạn mức tiền.</small>}
  </div>;
}

export function AdminCodLimits({ users }: { users: DeliveryUser[] }) {
  const [data, setData] = useState<CodOverview>();
  const [target, setTarget] = useState("");
  const [reload, setReload] = useState(0);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    void api<CodOverview>(path, { signal: controller.signal }).then(result => {
      if (!controller.signal.aborted) { setData(result); setError(""); }
    }).catch(e => { if (!controller.signal.aborted) setError(message(e)); });
    return () => controller.abort();
  }, [reload]);

  const options = new Map(users.filter(u => u.role === "SHIPPER").map(u => [u.id, u.name]));
  data?.shippers.forEach(s => options.set(s.shipperId, s.name));
  const current = data?.shippers.find(s => s.shipperId === Number(target));
  const policy = current?.policy ?? data?.defaults;
  const blocked = data?.shippers.filter(s => s.timeBlocked || s.amountBlocked).length;
  async function save(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault();
    if (saving) return;
    setSaving(true); setError(""); setNotice("");
    try {
      const form = event && new FormData(event.currentTarget);
      const result = form
        ? await api<CodOverview>(target ? path + "?shipperId=" + target : path,
            json("PUT", Object.fromEntries(fields.map(([key]) => [key, Number(form.get(key))]))))
        : await api<CodOverview>(path + "/" + target, { method: "DELETE" });
      setData(result);
      setNotice(form ? "Đã lưu. Hạn mức mới có hiệu lực ngay." : "Đã chuyển sang dùng mức chung.");
    } catch (e) { setError(message(e)); }
    finally { setSaving(false); }
  }
  return <section className={styles.panel} aria-labelledby="cod-limits-heading">
    <div className={styles.line}>
      <h2 id="cod-limits-heading">Hạn mức COD</h2>
      {data && <span>{data.defaults.limitHours} giờ hoặc {formatMoney(data.defaults.limitAmount)} · {blocked} shipper đang bị chặn</span>}
      <button type="button" className="delivery-secondary" disabled={saving}
        onClick={() => { setReload(v => v + 1); setNotice(""); }}>Làm mới COD</button>
    </div>
    {data && policy && <>
      <details>
        <summary>Cấu hình hạn mức và cảnh báo</summary>
        <label>Áp dụng cho
          <select value={target} disabled={saving} onChange={e => { setTarget(e.target.value); setNotice(""); setError(""); }}>
            <option value="">Mức chung cho shipper chưa có mức riêng</option>
            {target && !options.has(Number(target)) && <option value={target}>Shipper #{target}</option>}
            {Array.from(options, ([id, name]) => <option key={id} value={id}>{name} · #{id}</option>)}
          </select>
        </label>
        <small>Tìm thêm shipper ở bảng tài khoản bên dưới. Khi lưu riêng, cả 8 mốc sẽ độc lập với mức chung.</small>
        <form key={target + JSON.stringify(policy)} onSubmit={save}>
          <div className={styles.fields}>
            {fields.map(([key, label]) => <label key={key}>{label}
              <input type="number" name={key} min={1} max={key.endsWith("Hours") ? 8760 : Number.MAX_SAFE_INTEGER}
                step={1} defaultValue={policy[key]} required disabled={saving} />
            </label>)}
          </div>
          <p>Chặn khi chạm một trong hai hạn mức. Giờ chờ admin không tính vào hạn bàn giao. Tiền chờ xác nhận vẫn tính vào hạn mức.</p>
          <p>Giờ xác nhận tính từ 8 đến 17 giờ hằng ngày theo giờ Việt Nam. Các mốc còn lại tính theo giờ liên tục.</p>
          <div className={styles.line}>
            <button disabled={saving}>{saving ? "Đang lưu…" : target ? "Lưu mức riêng" : "Lưu mức chung"}</button>
            {current?.custom && <button className="delivery-secondary" type="button" disabled={saving} onClick={() => void save()}>Dùng lại mức chung</button>}
          </div>
        </form>
      </details>
      {!!data.shippers.length && <details>
        <summary>Theo dõi tiền COD và mức riêng ({data.shippers.length})</summary>
        {data.shippers.map(s => <Balance key={s.shipperId} state={s} admin />)}
      </details>}
    </>}
    {!data && !error && <span role="status">Đang tải hạn mức…</span>}
    {error && <span className="delivery-error" role="alert">{error}</span>}
    {notice && <span role="status">{notice}</span>}
  </section>;
}

export function useCodStatus(enabled: boolean, revision: number) {
  const [state, setState] = useState<CodLimitStatus>();
  const [error, setError] = useState("");
  useEffect(() => {
    if (!enabled) return;
    const controller = new AbortController();
    function load() {
      void api<CodLimitStatus>("/shipper/cod-limits", { signal: controller.signal }).then(result => {
        if (!controller.signal.aborted) { setState(result); setError(""); }
      }).catch(e => { if (!controller.signal.aborted) setError(message(e)); });
    }
    load();
    const timer = window.setInterval(load, 60000);
    window.addEventListener("focus", load);
    return () => { controller.abort(); clearInterval(timer); window.removeEventListener("focus", load); };
  }, [enabled, revision]);
  return {
    blocked: !error && (state?.timeBlocked || state?.amountBlocked),
    summary: error ? <p role="alert" className="delivery-error">{error}</p>
      : state && state.balance > 0 ? <Balance state={state} /> : null,
  };
}
