"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ShipperAssignment } from "@/features/delivery/ShipperAssignment";
import { ShippingLabelDownload } from "@/features/delivery/ShippingLabelDownload";
import { api, ApiError, json, message } from "@/lib/api";
import type { Exchange } from "@/types";
import { ExchangeItems } from "./ExchangeItems";
import { ExchangeContactDetails, ExchangeEvidence, ExchangeStatusLabel, exchangeLabels } from "./ExchangePanel";
import { ReplacementEta } from "./ReplacementEta";
import { ReturnPickupDate } from "./ReturnPickupDate";
import { ExchangeProgress } from "./ReturnProgress";

const dateFormat = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });
const dateInputFormat = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });
const milestoneLabels = { PICKED_UP: "Đã lấy hàng trả", INSPECTED: "Đã kiểm tra hàng hoàn" };
type Decision = "APPROVED" | "REJECTED" | keyof typeof milestoneLabels;

export function AdminExchangeDetail({ id, backHref }: { id: string; backHref: string }) {
  const path = "/admin/exchanges/" + id;
  const [request, setRequest] = useState<Exchange>();
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState("");
  const [missing, setMissing] = useState(false);
  const [assigning, setAssigning] = useState<"pickup" | "delivery">();
  const [note, setNote] = useState("");
  const [rejecting, setRejecting] = useState(false);
  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    api<Exchange>(path, { signal: controller.signal }).then(value => {
      if (!controller.signal.aborted) setRequest(value);
    }).catch(error => {
      if (controller.signal.aborted) return;
      if (error instanceof ApiError && error.status === 404) {
        setMissing(true);
        setRequest(undefined);
      } else setLoadError(message(error));
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [path, revision]);

  function refresh() {
    setLoadError("");
    setLoading(true);
    setRevision(value => value + 1);
  }

  async function decide(status: Decision) {
    const milestone = status === "PICKED_UP" || status === "INSPECTED";
    const decisionNote = milestone ? milestoneLabels[status] : status === "REJECTED" ? note.trim() : undefined;
    if ((status === "REJECTED" && !decisionNote) || busy || loading || assigning || loadError) return;
    setBusy(true);
    setActionError("");
    setNotice("");
    try {
      await api(path, json("PATCH", { status, note: decisionNote }));
      setNotice(status === "REJECTED" ? "Đã gửi lý do từ chối vào đơn hàng của khách." :
        milestone ? milestoneLabels[status] : exchangeLabels[status]);
      if (!milestone) setNote("");
      setRejecting(false);
      refresh();
    } catch (error) {
      setActionError(message(error));
    } finally {
      setBusy(false);
    }
  }

  const approved = request?.status === "APPROVED";
  const pending = request?.status === "REQUESTED";
  const canReject = approved && !!request?.returnInspectedAt;
  const showingRejection = canReject || (pending && rejecting);
  const canMarkReturn = approved && !request?.returnInspectedAt && (!!request?.returnPickedUpAt || !request?.returnShipperId);
  const actionsDisabled = loading || busy || !!loadError;
  const currentMilestone = request?.returnPickedUpAt ? "INSPECTED" : "PICKED_UP";
  const schedule = request?.replacementSchedule;

  return (
    <>
      <div className="order-detail-heading">
        <Link className="chip" href={backHref}>← Danh sách yêu cầu đổi hàng</Link>
        <h1>Yêu cầu đổi hàng #{id}</h1>
      </div>
      {loading && <p role="status">{request ? "Đang cập nhật…" : "Đang tải yêu cầu đổi hàng…"}</p>}
      {missing && <p role="status">Không tìm thấy yêu cầu đổi hàng.</p>}
      {loadError && <p className="error" role="alert">{loadError} <button className="chip" type="button" onClick={refresh}>Thử lại</button></p>}
      {notice && <p role="status">{notice}</p>}
      {actionError && <p className="error" role="alert">{actionError}</p>}
      {request && (
        <article className="dashboard-detail admin-exchange-detail">
          <div className="dashboard-toolbar">
            <ExchangeStatusLabel status={request.status} badge />
            <Link className="textlink" href={`/admin/orders/${request.orderId}`}>Đơn gốc #{request.orderId}</Link>
            <time dateTime={request.requestedAt}>Ngày gửi {dateFormat.format(new Date(request.requestedAt))}</time>
            <button className="exchange-button" type="button" disabled={loading || busy || !!assigning} onClick={refresh}>Cập nhật</button>
          </div>
          <ExchangeProgress request={request} />
          <h2>Sản phẩm đổi</h2>
          <ExchangeItems lines={request.lines} />
          <p><strong>Lý do đổi hàng</strong> · {request.reason}</p>
          {request.contact && <ExchangeContactDetails contact={request.contact} />}
          <ExchangeEvidence request={request} admin />
          {(request.hasPickupPhoto || request.hasDeliveryPhoto) && (
            <ul className="exchange-evidence" aria-label="Ảnh bàn giao của shipper">
              {request.hasPickupPhoto && <li><a className="chip" href={`/api${path}/handoff-photos/pickup`}
                target="_blank" rel="noreferrer">Xem ảnh lấy hàng trả</a></li>}
              {request.hasDeliveryPhoto && <li><a className="chip" href={`/api${path}/handoff-photos/delivery`}
                target="_blank" rel="noreferrer">Xem ảnh giao hàng thay thế</a></li>}
            </ul>
          )}
          {request.decisionNote && <p><strong>Ghi chú xử lý</strong> · {request.decisionNote}</p>}
          {request.completionNote && <p><strong>Ghi chú hoàn tất</strong> · {request.completionNote}</p>}

          {request.returnShipperName && <p><strong>Shipper lấy hàng trả</strong> · {request.returnShipperName}</p>}
          {request.returnShipperId && <ReturnPickupDate date={request.returnPickupDate} />}
          {schedule && <>
            <p><strong>Shipper giao hàng thay thế</strong> · {schedule.shipperName}</p>
            <ReplacementEta {...schedule} />
            {schedule.revisionReason && <p>Lý do đổi lịch · {schedule.revisionReason}</p>}
          </>}
          <div className="exchange-actions">
            {approved && !request.returnPickedUpAt && !assigning && (
              <button className="exchange-button exchange-button-primary" type="button" disabled={actionsDisabled}
                onClick={() => setAssigning("pickup")}>{request.returnShipperId ? "Sửa lịch lấy hàng" : "Phân công lấy hàng"}</button>
            )}
            {approved && request.returnInspectedAt && !assigning && (
              <button className="exchange-button exchange-button-primary" type="button" disabled={actionsDisabled}
                onClick={() => setAssigning("delivery")}>{schedule ? "Sửa phân công hoặc lịch giao" : "Phân công giao hàng thay thế"}</button>
            )}
            {(approved || request.status === "COMPLETED") && (
              <ShippingLabelDownload className="exchange-button exchange-label-download"
                path={`${path}/replacement-label`} filename={`MV-TH-${id}.pdf`}
                label="Tải mã vận đơn gửi hàng thay thế (PDF)" />
            )}
          </div>
          {approved && !request.returnPickedUpAt && assigning === "pickup" && (
            <ShipperAssignment<void> path={`${path}/pickup`}
              schedule={{ kind: "pickup", date: request.returnPickupDate, shipperId: request.returnShipperId,
                earliestDate: dateInputFormat.format(new Date(request.requestedAt)) }}
              onClose={() => setAssigning(undefined)} onAssigned={() => {
                setAssigning(undefined);
                setNotice("Đã phân công shipper lấy hàng trả.");
                refresh();
              }} />
          )}
          {approved && request.returnInspectedAt && assigning === "delivery" && (
            <ShipperAssignment<void> path={`${path}/replacement-delivery`}
              schedule={{ kind: "delivery", date: schedule?.revisedEta ?? schedule?.promisedDate, shipperId: schedule?.shipperId,
                earliestDate: dateInputFormat.format(new Date()), defaultEta: request.replacementDefaultEta }}
              onClose={() => setAssigning(undefined)} onAssigned={() => {
                setAssigning(undefined);
                setNotice("Đã lưu phân công giao hàng thay thế.");
                refresh();
              }} />
          )}
          {(pending || canMarkReturn || canReject) && (
            <div className="dashboard-form">
              {showingRejection && (
                <label>Lý do từ chối đổi hàng
                  <textarea value={note} maxLength={1000} autoFocus={pending && rejecting} disabled={actionsDisabled || !!assigning}
                    aria-describedby="exchange-rejection-help" onChange={event => setNote(event.target.value)} />
                  <small id="exchange-rejection-help">Khách hàng sẽ thấy nội dung này trong chi tiết đơn hàng.</small>
                </label>
              )}
              <div className="exchange-actions">
                {canMarkReturn && (
                  <button className={request.returnPickedUpAt ? "exchange-button exchange-button-primary" : "exchange-button"}
                    type="button" disabled={actionsDisabled || !!assigning} onClick={() => void decide(currentMilestone)}>
                    {milestoneLabels[currentMilestone]}
                  </button>
                )}
                {pending && !rejecting && <button className="exchange-button exchange-button-primary" type="button"
                  disabled={actionsDisabled} onClick={() => void decide("APPROVED")}>Duyệt đơn đổi hàng</button>}
                {pending && !rejecting && <button className="exchange-button exchange-button-danger" type="button"
                  disabled={actionsDisabled} onClick={() => setRejecting(true)}>Từ chối duyệt</button>}
                {showingRejection && <button className="exchange-button exchange-button-danger" type="button"
                  disabled={actionsDisabled || !!assigning || !note.trim()} onClick={() => void decide("REJECTED")}>
                  {pending ? "Xác nhận từ chối" : "Từ chối đổi hàng"}
                </button>}
                {pending && rejecting && <button className="exchange-button" type="button" disabled={busy} onClick={() => {
                  setRejecting(false);
                  setNote("");
                }}>Quay lại</button>}
              </div>
            </div>
          )}
        </article>
      )}
    </>
  );
}
