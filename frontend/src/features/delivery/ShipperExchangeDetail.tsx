"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { ExchangeItems } from "@/features/aftersale/ExchangeItems";
import { ReplacementEta } from "@/features/aftersale/ReplacementEta";
import { ReturnPickupDate } from "@/features/aftersale/ReturnPickupDate";
import { OrderItems } from "@/features/orders/OrderItems";
import { api, ApiError, json, message, money, statusLabel } from "@/lib/api";
import type { ShipperExchange, ShipperOriginalOrder } from "@/types";
import { exchangeHref, exchangeTasks, type ExchangeTask } from "./exchange-tasks";
import styles from "./shipper-returns.module.css";
import "@/features/aftersale/after-sale.css";

const dateTime = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Ho_Chi_Minh",
});

function useExchangeResource<T>(path: string) {
  const [result, setResult] = useState<{ data?: T; error?: string }>({});
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    void api<T>(path, { signal: request.signal }).then(data => {
      if (!request.signal.aborted) setResult({ data });
    }).catch(error => {
      if (!request.signal.aborted) setResult({ error: error instanceof ApiError && error.status === 404
        ? "Không tìm thấy yêu cầu được giao cho bạn." : message(error) });
    });
    return () => request.abort();
  }, [path, revision]);
  return { ...result, reload: () => { setResult({}); setRevision(value => value + 1); } };
}

function LoadState({ error, reload }: { error?: string; reload: () => void }) {
  return error
    ? <div className={styles.panel} role="alert"><p>{error}</p><button type="button" onClick={reload}>Thử lại</button></div>
    : <p className={styles.queueMessage} role="status">Đang tải chi tiết…</p>;
}

function HandoffForm({ exchange, onComplete }: { exchange: ShipperExchange; onComplete: () => void }) {
  const task = exchangeTasks[exchange.task];
  const [photo, setPhoto] = useState<File>();
  const [preview, setPreview] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [reporting, setReporting] = useState(false);

  useEffect(() => {
    if (!photo) { setPreview(""); return; }
    const url = URL.createObjectURL(photo);
    setPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [photo]);

  async function complete(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!photo || busy) return;
    setBusy(true);
    setError("");
    try {
      const body = new FormData();
      body.set("photo", photo);
      await api<void>(`/shipper/${task.route}/${exchange.id}/complete`, {
        method: "POST", body, signal: AbortSignal.timeout(60000),
      });
      onComplete();
    } catch (error) {
      setError(error instanceof DOMException && error.name === "TimeoutError"
        ? "Gửi ảnh quá lâu. Vui lòng thử lại." : message(error));
    } finally {
      setBusy(false);
    }
  }

  async function reportFailure(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const reason = String(new FormData(event.currentTarget).get("reason") ?? "").trim();
    setBusy(true);
    setError("");
    try {
      await api<void>(`/shipper/${task.route}/${exchange.id}/failed`, json("POST", { reason }));
      onComplete();
    } catch (error) { setError(message(error)); }
    finally { setBusy(false); }
  }

  if (reporting) return (
    <form className={`${styles.panel} ${styles.handoff}`} onSubmit={reportFailure}>
      <h2>{exchange.task === "pickup" ? "Báo lấy hàng thất bại" : "Báo giao hàng thất bại"}</h2>
      <label>Lý do <textarea name="reason" required maxLength={500} /></label>
      {error && <p className="delivery-error" role="alert">{error}</p>}
      <button type="submit" disabled={busy}>{busy ? "Đang gửi…" : "Gửi báo cáo"}</button>
      <button type="button" disabled={busy} onClick={() => { setReporting(false); setError(""); }}>Quay lại</button>
    </form>
  );

  return (
    <form className={`${styles.panel} ${styles.handoff}`} onSubmit={complete}>
      <h2>{task.action}</h2>
      <label>{task.photo}
        <input type="file" accept="image/jpeg,image/png" capture="environment" required disabled={busy}
          aria-describedby="exchange-photo-help" onChange={event => {
            const file = event.currentTarget.files?.[0];
            if (file && (!file.size || file.size > 5 * 1024 * 1024)) {
              event.currentTarget.value = "";
              setPhoto(undefined);
              setError("Chọn ảnh có dung lượng tối đa 5 MB.");
              return;
            }
            setPhoto(file);
            setError("");
          }} />
      </label>
      <small id="exchange-photo-help">Ảnh JPEG hoặc PNG, tối đa 5 MB. Tránh để lộ thông tin riêng tư của khách.</small>
      {preview && photo && <img className="exchange-handoff-preview" src={preview} alt="Ảnh kiện hàng đã chọn" />}
      {error && <p className="delivery-error" role="alert">{error}</p>}
      <button type="submit" disabled={busy || !photo}>{busy ? "Đang gửi ảnh…" : task.action}</button>
      <button type="button" disabled={busy} onClick={() => { setReporting(true); setError(""); }}>
        {exchange.task === "pickup" ? "Không lấy được hàng" : "Không giao được hàng"}
      </button>
    </form>
  );
}

function stageStatus(exchange: ShipperExchange) {
  const task = exchangeTasks[exchange.task];
  if (exchange.completedAt) return task.done;
  if (exchange.actionable) return task.pending;
  if (exchange.status === "REJECTED") return "Đã từ chối";
  if (exchange.status === "CANCELLED") return "Đã hủy";
  if (exchange.failureNote) return "Thất bại · Chờ phân công lại";
  return "Chưa sẵn sàng";
}

export function ShipperExchangeDetail({ id, kind }: { id: string; kind?: ExchangeTask }) {
  const { data, error, reload } = useExchangeResource<ShipperExchange>(`/shipper/exchanges/${id}${kind ? `?task=${kind}` : ""}`);
  const [notice, setNotice] = useState("");
  const task = data && exchangeTasks[data.task];

  return (
    <main className={`delivery-page shipper-workspace-page ${styles.page}`}>
      <Link href="/shipper/returns" className={styles.back}>← Đơn hoàn hàng</Link>
      <header className={styles.hero} data-task={data?.task}>
        {task && <p>{task.title}</p>}
        <h1>Đơn hoàn #{id}</h1>
        {data && <div className={styles.heroMeta}>
          <span className={styles.status}>{stageStatus(data)}</span>
          <Link href={`${exchangeHref(id)}/order?task=${data.task}`} className={styles.orderLink}>Đơn gốc #{data.orderId} →</Link>
        </div>}
      </header>
      {notice && <p role="status" className={styles.notice}>{notice}</p>}
      {!data || !task ? <LoadState error={error} reload={reload} /> : <>
        <div className={styles.detailGrid}>
          <section className={styles.panel}>
            <h2>Thông tin {data.task === "pickup" ? "lấy hàng" : "giao hàng"}</h2>
            <div className={styles.contact}>
              <strong>{data.contact.recipient}</strong>
              <a href={`tel:${data.contact.phone}`}>{data.contact.phone}</a>
              <span>{data.contact.address}</span>
            </div>
          </section>
          <section className={styles.panel}>
            <h2>Lịch và vận đơn</h2>
            {data.task === "pickup" ? <ReturnPickupDate date={data.returnPickupDate} />
              : data.promisedDate ? <ReplacementEta {...data} promisedDate={data.promisedDate} /> : <p>Chưa hẹn ngày</p>}
            <p>Mã vận đơn <strong>{task.tracking}-{data.id}</strong></p>
            {data.completedAt && <p>Hoàn thành <time dateTime={data.completedAt}>{dateTime.format(new Date(data.completedAt))}</time></p>}
          </section>
        </div>
        <section className={styles.panel}>
          <h2>Sản phẩm trong đơn hoàn</h2>
          <ExchangeItems lines={data.lines} />
        </section>
        {data.failureNote && <p className={styles.notice}>Lý do thất bại · {data.failureNote}</p>}
        {data.actionable && <HandoffForm exchange={data} onComplete={() => {
          setNotice(`Đã cập nhật lượt bàn giao cho đơn hoàn #${id}.`);
          reload();
        }} />}
      </>}
    </main>
  );
}

export function ShipperExchangeOriginalOrder({ id, kind }: { id: string; kind?: ExchangeTask }) {
  const { data, error, reload } = useExchangeResource<ShipperOriginalOrder>(`/shipper/exchanges/${id}/order`);

  return (
    <main className={`delivery-page shipper-workspace-page ${styles.page}`}>
      <Link href={exchangeHref(id, kind)} className={styles.back}>← Đơn hoàn #{id}</Link>
      <header className={styles.hero}>
        <h1>{data ? `Đơn gốc #${data.id}` : "Đơn gốc"}</h1>
        {data && <div className={styles.heroMeta}>
          <span className={styles.status}>{statusLabel[data.status] ?? data.status}</span>
          <time dateTime={data.createdAt}>{dateTime.format(new Date(data.createdAt))}</time>
        </div>}
      </header>
      {!data ? <LoadState error={error} reload={reload} /> : <section className={styles.panel}>
        <h2>Sản phẩm trong đơn gốc</h2>
        <OrderItems items={data.items} />
        <p className={styles.total}>Tổng tiền <strong>{money(data.total)}</strong></p>
      </section>}
    </main>
  );
}
