"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { DashboardFacts } from "@/components/layout/DashboardTable";
import { ShipperAssignment } from "@/features/delivery/ShipperAssignment";
import { ShippingLabelDownload } from "@/features/delivery/ShippingLabelDownload";
import { api, ApiError, json, message } from "@/lib/api";
import type { Exchange } from "@/types";
import { ExchangeItems } from "./ExchangeItems";
import { ExchangeEvidence, ExchangeStatusLabel, exchangeLabels } from "./ExchangePanel";
import { ReplacementEta } from "./ReplacementEta";
import { ReturnPickupDate } from "./ReturnPickupDate";
import { ExchangeProgress } from "./ReturnProgress";

const dateFormat = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });
const dateInputFormat = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short" });
const milestoneLabels = { PICKED_UP: "Đã lấy hàng trả", INSPECTED: "Đã kiểm tra hàng hoàn" };
type Decision = "APPROVED" | "REJECTED" | "RETURNED_TO_CUSTOMER" | keyof typeof milestoneLabels;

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
  const [replacementInStore, setReplacementInStore] = useState(false);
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
    const needsNote = status === "REJECTED" || status === "RETURNED_TO_CUSTOMER";
    const decisionNote = milestone ? milestoneLabels[status] : needsNote ? note.trim() : undefined;
    if ((needsNote && !decisionNote) || busy || loading || assigning || loadError) return;
    setBusy(true);
    setActionError("");
    setNotice("");
    try {
      await api(path, json("PATCH", { status, note: decisionNote, replacementInStore }));
      setNotice(status === "REJECTED" ? "Đã gửi lý do từ chối vào đơn hàng của khách." :
        status === "RETURNED_TO_CUSTOMER" ? "Đã ghi nhận khách nhận lại hàng." :
          milestone ? milestoneLabels[status] : exchangeLabels[status]);
      setReplacementInStore(false);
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
          <DashboardFacts label="Thông tin yêu cầu đổi hàng">
            <tr><th scope="row">Trạng thái</th><td><ExchangeStatusLabel status={request.status} badge /></td></tr>
            <tr><th scope="row">Đơn gốc</th><td><Link className="textlink" href={`/admin/orders/${request.orderId}`}>Đơn gốc #{request.orderId}</Link></td></tr>
            <tr><th scope="row">Ngày gửi</th><td><time dateTime={request.requestedAt}>{dateFormat.format(new Date(request.requestedAt))}</time></td></tr>
            <tr><th scope="row">Lý do đổi hàng</th><td>{request.reason}</td></tr>
            {request.contact && <>
              <tr><th scope="row">Người nhận</th><td>{request.contact.recipient}</td></tr>
              <tr><th scope="row">Số điện thoại</th><td><a href={`tel:${request.contact.phone}`}>{request.contact.phone}</a></td></tr>
              <tr><th scope="row">Địa chỉ lấy và giao hàng</th><td>{request.contact.address}</td></tr>
            </>}
            {request.decisionNote && <tr><th scope="row">Ghi chú xử lý</th><td>{request.decisionNote}</td></tr>}
            {request.completionNote && <tr><th scope="row">Ghi chú hoàn tất</th><td>{request.completionNote}</td></tr>}
            {approved && request.pickupFailureNote && <tr><th scope="row">Lấy hàng thất bại</th><td>{request.pickupFailureNote}</td></tr>}
            {approved && request.replacementFailureNote && <tr><th scope="row">Giao hàng thay thế thất bại</th><td>{request.replacementFailureNote}</td></tr>}
            {request.rejectedReturnStatus === "RETURNED_TO_CUSTOMER" && <tr><th scope="row">Hàng gốc</th><td>Đã trả hàng gốc cho khách.</td></tr>}
            {request.returnShipperName && <tr><th scope="row">Shipper lấy hàng trả</th><td>{request.returnShipperName}</td></tr>}
            {request.returnShipperId && <tr><th scope="row">Lịch lấy hàng trả</th><td><ReturnPickupDate date={request.returnPickupDate} /></td></tr>}
            {schedule && <>
              <tr><th scope="row">Shipper giao hàng thay thế</th><td>{schedule.shipperName}</td></tr>
              <tr><th scope="row">Lịch giao hàng thay thế</th><td><ReplacementEta {...schedule} /></td></tr>
              {schedule.revisionReason && <tr><th scope="row">Lý do đổi lịch</th><td>{schedule.revisionReason}</td></tr>}
            </>}
          </DashboardFacts>
          <div className="dashboard-toolbar"><button className="exchange-button" type="button" disabled={loading || busy || !!assigning} onClick={refresh}>Cập nhật</button></div>
          <ExchangeProgress request={request} />
          <h2>Sản phẩm đổi</h2>
          <ExchangeItems lines={request.lines} table />
          <ExchangeEvidence request={request} admin />
          {(request.hasPickupPhoto || request.hasDeliveryPhoto) && (
            <ul className="exchange-evidence" aria-label="Ảnh bàn giao của shipper">
              {request.hasPickupPhoto && <li><a className="chip" href={`/api${path}/handoff-photos/pickup`}
                target="_blank" rel="noreferrer">Xem ảnh lấy hàng trả</a></li>}
              {request.hasDeliveryPhoto && <li><a className="chip" href={`/api${path}/handoff-photos/delivery`}
                target="_blank" rel="noreferrer">Xem ảnh giao hàng thay thế</a></li>}
            </ul>
          )}
          {request.rejectedReturnStatus === "AWAITING_RETURN_TO_CUSTOMER" && (
            <form className="exchange-actions" onSubmit={event => { event.preventDefault(); void decide("RETURNED_TO_CUSTOMER"); }}>
              <label>Kết quả trả hàng gốc cho khách
                <textarea required maxLength={1000} value={note} onChange={event => setNote(event.target.value)} />
              </label>
              <button className="exchange-button" disabled={actionsDisabled || !note.trim()}>Xác nhận khách đã nhận lại hàng</button>
            </form>
          )}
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
                <>
                <label>Lý do từ chối đổi hàng
                  <textarea value={note} maxLength={1000} autoFocus={pending && rejecting} disabled={actionsDisabled || !!assigning}
                    aria-describedby="exchange-rejection-help" onChange={event => setNote(event.target.value)} />
                  <small id="exchange-rejection-help">Khách hàng sẽ thấy nội dung này trong chi tiết đơn hàng.</small>
                </label>
                  {schedule && <label>
                    <input type="checkbox" checked={replacementInStore}
                      onChange={event => setReplacementInStore(event.target.checked)} />
                    Đã kiểm tra đủ hàng thay thế còn bán được tại kho
                  </label>}
                </>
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
                  disabled={actionsDisabled || !!assigning || !note.trim() || (!!schedule && !replacementInStore)}
                  onClick={() => void decide("REJECTED")}>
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
