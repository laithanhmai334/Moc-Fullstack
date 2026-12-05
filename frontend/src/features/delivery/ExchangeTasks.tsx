"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { DashboardPager } from "@/components/layout/DashboardTable";
import { useDashboardRows } from "@/features/admin/useDashboardRows";
import { ReturnPickupDate } from "@/features/aftersale/ReturnPickupDate";
import { ReplacementEta } from "@/features/aftersale/ReplacementEta";
import { api, message } from "@/lib/api";
import type { ExchangeDelivery, ExchangePickup } from "@/types";
import { ShipperOrderDialog } from "./ShipperOrderDialog";
import { ShipperOrderRow, ShipperOrderTable } from "./ShipperOrderTable";
import { formatDeliveryDate } from "./types";

const tasks = {
  pickup: {
    route: "exchange-pickups", title: "Lấy hàng trả", tracking: "MV-TR",
    action: "Xác nhận đã lấy hàng", done: "Đã lấy hàng trả", empty: "Chưa có kiện hàng trả cần lấy.",
    instruction: "Chỉ xác nhận khi đã nhận kiện hàng trả",
    photoLabel: "Ảnh kiện hàng khi lấy",
    status: "Chờ lấy hàng", scheduleLabel: "Lấy hàng từ ngày",
  },
  delivery: {
    route: "exchange-deliveries", title: "Giao hàng thay thế", tracking: "MV-TH",
    action: "Xác nhận đã giao hàng", done: "Đã giao hàng thay thế", empty: "Chưa có kiện hàng thay thế cần giao.",
    instruction: "Chỉ xác nhận khi đã giao kiện hàng thay thế cho khách",
    photoLabel: "Ảnh kiện hàng khi giao",
    status: "Chờ giao hàng", scheduleLabel: "Dự kiến giao",
  },
};

function taskSchedule(row: ExchangePickup | ExchangeDelivery) {
  if ("promisedDate" in row) {
    const date = row.revisedEta ?? row.promisedDate;
    return (
      <>
        {!row.revisedEta && row.etaFrom && row.etaFrom !== date &&
          <><time dateTime={row.etaFrom}>{formatDeliveryDate(row.etaFrom)}</time> – </>}
        <time dateTime={date}>{formatDeliveryDate(date)}</time>
      </>
    );
  }
  const date = row.returnPickupDate;
  return date ? <time dateTime={date}>{formatDeliveryDate(date)}</time> : "—";
}

export function ExchangeTasks({ kind }: { kind: keyof typeof tasks }) {
  const task = tasks[kind];
  const headingId = task.route + "-heading";
  const endpoint = "/shipper/" + task.route;
  const [page, setPage] = useState(0);
  const { rows, more, loading, error, refresh } = useDashboardRows<ExchangePickup | ExchangeDelivery>(endpoint, page);
  const heading = useRef<HTMLHeadingElement>(null);
  const [selected, setSelected] = useState<ExchangePickup | ExchangeDelivery>();
  const [photo, setPhoto] = useState<File>();
  const [preview, setPreview] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    if (notice && !selected) heading.current?.focus();
  }, [notice, selected]);

  useEffect(() => {
    if (!photo) {
      setPreview("");
      return;
    }
    const url = URL.createObjectURL(photo);
    setPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [photo]);

  function dismiss() {
    setSelected(undefined);
    setPhoto(undefined);
  }

  async function complete(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selected || !photo || busy) return;
    const { id } = selected;
    setBusy(true);
    setActionError("");
    setNotice("");
    try {
      const body = new FormData();
      body.set("photo", photo);
      await api<void>(`${endpoint}/${id}/complete`, {
        method: "POST",
        body,
        signal: AbortSignal.timeout(60000),
      });
      dismiss();
      setNotice(`${task.done} cho yêu cầu #${id}.`);
      if (page > 0 && rows?.length === 1) setPage(value => value - 1);
      else refresh();
    } catch (error) {
      setActionError(error instanceof DOMException && error.name === "TimeoutError"
        ? "Gửi ảnh quá lâu. Vui lòng thử lại." : message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="shipper-queue" aria-labelledby={headingId}>
      <header>
        <h2 ref={heading} id={headingId} tabIndex={-1}>{task.title}</h2>
        <button className="delivery-secondary" type="button" onClick={refresh} disabled={loading || busy}>
          Làm mới
        </button>
      </header>
      {loading && <p role="status">Đang tải danh sách…</p>}
      {notice && <p role="status">{notice}</p>}
      {error && <p className="delivery-error" role="alert">{error}</p>}
      {rows?.length === 0 && <p>{task.empty}</p>}
      {!!rows?.length && (
        <ShipperOrderTable label={task.title} scheduleLabel={task.scheduleLabel}>
          {rows.map(row => (
            <ShipperOrderRow key={row.id} orderId={row.orderId} recipient={row.recipient} status={task.status}
              schedule={taskSchedule(row)} onOpen={() => {
                setActionError("");
                setNotice("");
                setSelected(row);
              }} />
          ))}
        </ShipperOrderTable>
      )}
      {(more || page > 0) && (
        <DashboardPager label={`Phân trang ${task.title.toLowerCase()}`} page={page} more={more}
          busy={loading || busy} onPage={setPage} />
      )}
      {selected && (
        <ShipperOrderDialog orderId={selected.orderId} busy={busy} onClose={dismiss}>
          <p><span className="badge">{task.status}</span></p>
          <p><strong>{selected.recipient}</strong> · <a href={`tel:${selected.phone}`}>{selected.phone}</a></p>
          <p>{selected.address}</p>
          {"promisedDate" in selected ? <ReplacementEta {...selected} /> : <ReturnPickupDate date={selected.returnPickupDate} />}
          <p>Yêu cầu đổi hàng #{selected.id} · Mã vận đơn <strong>{task.tracking}-{selected.id}</strong></p>
          <form className="delivery-form" onSubmit={complete}>
            <h3>{task.action}</h3>
            <p>{task.instruction}.</p>
            <label>{task.photoLabel}
              <input type="file" accept="image/jpeg,image/png" capture="environment" required disabled={busy}
                aria-describedby={task.route + "-photo-help"}
                onChange={event => {
                  const file = event.currentTarget.files?.[0];
                  if (file && (!file.size || file.size > 5 * 1024 * 1024)) {
                    event.currentTarget.value = "";
                    setPhoto(undefined);
                    setActionError("Chọn ảnh có dung lượng tối đa 5 MB.");
                    return;
                  }
                  setPhoto(file);
                  setActionError("");
                }} />
            </label>
            <small id={task.route + "-photo-help"}>Bắt buộc. Ảnh JPEG hoặc PNG, tối đa 5 MB. Chụp kiện hàng và tránh để lộ thông tin riêng tư của khách.</small>
            {preview && photo && <img className="exchange-handoff-preview" src={preview} alt="Ảnh kiện hàng đã chọn" />}
            {actionError && <p className="delivery-error" role="alert">{actionError}</p>}
            {busy && <p role="status">Đang gửi ảnh và lưu xác nhận…</p>}
            <button type="submit" disabled={busy || !photo}>{photo && actionError ? "Thử lại" : task.action}</button>
          </form>
        </ShipperOrderDialog>
      )}
    </section>
  );
}
