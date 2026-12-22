"use client";

import { useEffect, useState, type FormEvent } from "react";
import { incidentLabel } from "@/features/faults/Faults";
import { DashboardFacts, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message, money } from "@/lib/api";
import type { Order, OrderDispute, OrderDisputeKind } from "@/types";
import styles from "./OrderDisputePanel.module.css";

const titles: Record<OrderDisputeKind, string> = {
  PAYMENT: "Thanh toán lỗi",
  REFUND: "Chưa nhận tiền hoàn",
  NOT_RECEIVED: "Chưa nhận được hàng",
  DELIVERY_FAULT: "Đối chiếu lần giao thất bại",
};

const states: Record<OrderDispute["state"], string> = {
  OPEN: "Chờ đối chiếu",
  BANK_DETAILS: "Chờ khách bổ sung tài khoản",
  MANUAL_REFUND: "Chờ shop chuyển khoản hoàn tiền",
  APPROVED: "Đã đồng ý",
  REJECTED: "Đã hủy yêu cầu đối chiếu",
  REFUNDED: "Đã hoàn tiền",
};
const faultRoles = { CUSTOMER: "Khách hàng", EMPLOYEE: "Nhân viên", SHIPPER: "Shipper" } as const;
const sources = { CUSTOMER: "Khách hàng", STAFF: "Nhân viên", DECISION: "Phản hồi của shop", DELIVERY: "Giao hàng" };
const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Ho_Chi_Minh",
});

function EvidenceFields({ required = false }: { required?: boolean }) {
  return <>
    <label>Nội dung <textarea name="note" required maxLength={500} /></label>
    <label>
      <span>Ảnh bằng chứng{required ? <span className="required-mark" aria-hidden="true"> *</span> : " (nếu có)"}</span>
      <input name="photo" type="file" accept="image/jpeg,image/png" required={required} />
    </label>
  </>;
}

export function OrderDisputePanel({ order, path, staff, canDecide, onUpdated }: {
  order: Order;
  path: string;
  staff: boolean;
  canDecide: boolean;
  onUpdated: () => void;
}) {
  const base = `${path}/disputes`;
  const [cases, setCases] = useState<OrderDispute[]>();
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState("");
  const [kind, setKind] = useState<OrderDisputeKind>();

  useEffect(() => {
    const controller = new AbortController();
    const load = () => api<OrderDispute[]>(base, { signal: controller.signal }).then(setCases)
      .catch(error => { if (!controller.signal.aborted) setProblem(message(error)); });
    void load();
    const poll = window.setInterval(() => void load(), 20_000);
    return () => { controller.abort(); window.clearInterval(poll); };
  }, [base, revision]);

  async function submit(event: FormEvent<HTMLFormElement>, url: string, fields: Record<string, string> = {}, asJson = false) {
    event.preventDefault();
    const form = event.currentTarget;
    const data = new FormData(form, (event.nativeEvent as SubmitEvent).submitter);
    Object.entries(fields).forEach(([key, value]) => data.set(key, value));
    setBusy(true);
    setProblem("");
    try {
      await api(url, asJson ? json("POST", Object.fromEntries(data)) : { method: "POST", body: data });
      form.reset();
      setKind(undefined);
      setRevision(value => value + 1);
      onUpdated();
    } catch (error) { setProblem(message(error)); }
    finally { setBusy(false); }
  }

  const available: OrderDisputeKind[] = [];
  if (!staff && cases) {
    if (order.status === "PENDING" && order.payment?.method === "SEPAY" && order.payment.status !== "PAID")
      available.push("PAYMENT");
    if (order.status === "CANCELLED" && order.refundStatus && order.payment?.method === "SEPAY")
      available.push("REFUND");
    if (order.status === "DELIVERED" && order.deliveryStatus === "DELIVERED"
        && (!order.customerReceivedAt || order.receivedAutomatically)) available.push("NOT_RECEIVED");
  }
  const hasOpen = (type: OrderDisputeKind) => cases?.some(item => item.kind === type
    && (!["APPROVED", "REJECTED", "REFUNDED"].includes(item.state) || type === "NOT_RECEIVED" && item.state === "REJECTED"));
  const actions = available.filter(type => !hasOpen(type));
  if (!staff && !problem && !actions.length && !cases?.length) return null;

  return <section className={styles.panel} aria-labelledby="order-disputes-heading">
    <div className={styles.heading}>
      <h2 id="order-disputes-heading">Đối chiếu đơn hàng</h2>
      {actions.map(type => <button className="chip" type="button" key={type} aria-expanded={kind === type}
        onClick={() => setKind(kind === type ? undefined : type)}>
        Báo {titles[type].toLocaleLowerCase("vi-VN")}
      </button>)}
    </div>
    {problem && <p className="error" role="alert">{problem} <button type="button" className="chip" onClick={() => {
      setProblem("");
      setRevision(value => value + 1);
    }}>Tải lại</button></p>}
    {!cases && !problem && <p role="status">Đang tải yêu cầu…</p>}
    {staff && !cases?.length && cases && <p>Chưa có yêu cầu đối chiếu.</p>}
    {kind && actions.includes(kind) && <form className="dashboard-form" onSubmit={event => void submit(event, base, { kind })}>
      <h3>{titles[kind]}</h3>
      {kind === "PAYMENT" && <p>Vui lòng đính kèm ảnh chuyển khoản (JPEG hoặc PNG) để shop tra cứu.</p>}
      <EvidenceFields required={kind === "PAYMENT"} />
      <button disabled={busy} className="chip">Gửi yêu cầu</button>
    </form>}
    {staff && <details>
      <summary>Báo lỗi nhân viên</summary>
      <form className="dashboard-form" onSubmit={event => void submit(event, `${base}/employee-fault`)}>
        <label>Loại sự cố
          <select name="cause" required defaultValue="">
            <option value="" disabled>Chọn sự cố</option>
            {order.deliveryStatus === "FAILED" && <option value="DELIVERY">Liên quan lần giao thất bại gần nhất</option>}
            <option value="PACKING">Đóng gói sai</option>
            <option value="ADVICE">Tư vấn sai</option>
            <option value="PROCESSING">Xử lý đơn sai</option>
          </select>
        </label>
        {order.deliveryStatus === "FAILED" && <p>Nếu cùng lần giao thất bại, chọn mục liên quan lần giao để đối chiếu chung. Chỉ chọn loại khác cho sự cố độc lập.</p>}
        <label>Mã tài khoản nhân viên <input name="employee" required inputMode="numeric" pattern="[0-9]+" /></label>
        <EvidenceFields />
        <button disabled={busy} className="chip">Gửi để Admin đối chiếu</button>
      </form>
    </details>}
    {cases?.map(item => {
      const itemPath = `${base}/${item.id}`;
      const standaloneNote = !item.evidence.some(entry => entry.note === item.note);
      const photo = (id: number) => <a className={styles.photo} href={`/api${itemPath}/evidence/${id}`}
        target="_blank" rel="noopener" title="Mở ảnh trong thẻ mới">
        <svg aria-hidden="true" width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round">
          <rect x="3" y="3" width="18" height="18" rx="3" />
          <circle cx="8.5" cy="8.5" r="1.5" />
          <path d="m3 18 5-5 3 3 5-6 5 6" />
        </svg>
        Xem ảnh bằng chứng
      </a>;
      return <details key={item.id} open={["OPEN", "BANK_DETAILS", "MANUAL_REFUND"].includes(item.state) || undefined}>
        <summary>
          <span className={styles.title}>{item.incident ? incidentLabel(item.incident) : titles[item.kind]}
            {item.createdAt && <time dateTime={item.createdAt}>{dateFormat.format(new Date(item.createdAt))}</time>}
          </span>
          <span className={styles.status} data-state={item.state}>{states[item.state]}</span>
        </summary>
        {staff && (item.faultRole || standaloneNote) && <DashboardFacts label={`Thông tin đối chiếu #${item.id}`}>
          {item.faultRole && <tr><th scope="row">Người cần đối chiếu</th><td>{faultRoles[item.faultRole]}{item.subjectName && ` · ${item.subjectName}`}</td></tr>}
          {standaloneNote && <tr><th scope="row">Nội dung</th><td>{item.note}</td></tr>}
        </DashboardFacts>}
        {!staff && item.faultRole && <p>Người cần đối chiếu · {faultRoles[item.faultRole]}{item.subjectName && ` · ${item.subjectName}`}</p>}
        {!staff && standaloneNote && <p>{item.note}</p>}
        {item.evidence.length > 0 && (staff ? <DashboardTable wide label={`Bằng chứng đối chiếu #${item.id}`} columns={["Nội dung", "Ảnh"]}>
          {item.evidence.map(entry => <tr key={entry.id}>
            <th scope="row">{entry.note}</th><td>{entry.hasPhoto ? photo(entry.id) : "—"}</td>
          </tr>)}
        </DashboardTable> : <ul className={styles.evidence}>
          {item.evidence.map(entry => <li key={entry.id}>
            <div><strong>{sources[entry.source]}</strong><p>{entry.note}</p></div>
            {entry.hasPhoto && photo(entry.id)}
          </li>)}
        </ul>)}
        {staff && item.decisionNote && !item.evidence.some(entry => entry.note === item.decisionNote) && <p>{item.decisionNote}</p>}
        {staff && item.state === "OPEN" && canDecide && (
          <form className="dashboard-form" onSubmit={event => void submit(event, `${itemPath}/decision`)}>
            <h3>Quyết định đối chiếu</h3>
            {(item.kind === "DELIVERY_FAULT" || item.kind === "NOT_RECEIVED") && <>
              <label>Mức độ khi xác nhận lỗi
                <select name="severity" key={item.incident} defaultValue={item.incident?.startsWith("cod48-") ? "CRITICAL" : "MINOR"}
                  disabled={item.incident?.startsWith("cod48-")}>
                  <option value="MINOR">Nhẹ</option><option value="MAJOR">Nặng</option>
                  <option value="CRITICAL">Nghiêm trọng</option>
                </select>
              </label>
              {item.incident && cases.filter(c => c.incident === item.incident && c.state === "OPEN").length > 1 &&
                <p>Đồng ý ghi lỗi cho {item.subjectName || "người này"} sẽ đóng các báo cáo khác cùng sự cố. Nếu không có lỗi, từ chối từng báo cáo.</p>}
              {item.faultRole === "CUSTOMER" && <p>Đồng ý sẽ hủy đơn và ghi lỗi cho khách.</p>}
              {item.kind === "NOT_RECEIVED" && <p>Đồng ý sẽ ghi lỗi cho shipper và mở lại đơn để giao lại.</p>}
            </>}
            {item.kind === "PAYMENT" && order.payment?.status !== "PAID" &&
              <p>Đồng ý sẽ ghi nhận đã nhận đủ tiền và xác nhận đơn để phân công giao hàng.</p>}
            {(item.kind === "REFUND" || item.kind === "NOT_RECEIVED") && <p>Từ chối cần kèm ảnh bằng chứng.</p>}
            <EvidenceFields />
            <div className="order-cancel-actions">
              <button className="chip" name="approve" value="true" disabled={busy}>Đồng ý</button>{" "}
              <button className="chip" name="approve" value="false" disabled={busy}>Từ chối</button>
            </div>
          </form>
        )}
        {!staff && item.state === "BANK_DETAILS" &&
          <form className="dashboard-form" onSubmit={event => void submit(event, `${itemPath}/bank`, {}, true)}>
            <label>Ngân hàng <input name="bank" maxLength={100} required /></label>
            <label>Số tài khoản <input name="number" inputMode="numeric" pattern="[0-9]{4,34}" required /></label>
            <label>Tên chủ tài khoản <input name="name" maxLength={100} required /></label>
            <button disabled={busy} className="chip">Gửi thông tin hoàn tiền</button>
          </form>}
        {canDecide && item.state === "MANUAL_REFUND" && <div>
          <DashboardFacts label={`Tài khoản nhận tiền hoàn #${item.id}`}>
            <tr><th scope="row">Ngân hàng</th><td>{item.bankName}</td></tr>
            <tr><th scope="row">Số tài khoản</th><td>{item.accountNumber}</td></tr>
            <tr><th scope="row">Tên chủ tài khoản</th><td>{item.accountName}</td></tr>
          </DashboardFacts>
          {item.refundDue ? <form className="dashboard-form"
            onSubmit={event => void submit(event, `${itemPath}/refund`, { amount: String(item.refundDue) })}>
            <p>Số tiền cần hoàn · <strong>{money(item.refundDue)}</strong></p>
            <label>Mã giao dịch <input name="reference" maxLength={100} required /></label>
            <EvidenceFields required />
            <button disabled={busy} className="chip">Ghi nhận đã chuyển khoản</button>
          </form> : <p>Đang chờ xác minh khoản hoàn còn lại.</p>}
        </div>}
      </details>;
    })}
  </section>;
}
