"use client";

import { usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import Link from "next/link";
import { Fragment, useEffect, useState, type FormEvent } from "react";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { Fault, FaultHistory, FaultSummary, PendingFault } from "@/types";
import styles from "./faults.module.css";

const faultFields: FilterField<Fault>[] = [
  ["Mã đơn", "number", r => r.orderId],
  ["Ngày ghi nhận", "date", r => r.createdAt],
  ["Mức độ", "choice", r => r.severity ?? "MINOR", {MINOR:"Nhẹ", MAJOR:"Nặng", CRITICAL:"Nghiêm trọng"}],
  ["Nội dung", "text", r => r.note],
  ["Trạng thái", "text", r => r.revokedAt ? "Đã thu hồi" : r.appealResult ? "Giữ nguyên" : r.appealNote ? "Chờ xử lý khiếu nại" : "Đã xác nhận"],
];
async function faultPage(path: string, page: number, _cursor: string | undefined, signal: AbortSignal) {
  const result = await api<FaultHistory>(path + "?page=" + page, { signal });
  return { rows: result.items.slice(0,25), next: result.items.length > 25 ? String(page + 1) : undefined };
}

const roles = { CUSTOMER: "Khách hàng", SHIPPER: "Shipper", EMPLOYEE: "Nhân viên" };
const levels = { MINOR: "Nhẹ", MAJOR: "Nặng", CRITICAL: "Nghiêm trọng" };
const date = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Ho_Chi_Minh",
});
const views = { pending: "Chờ duyệt", appeals: "Khiếu nại", history: "Lịch sử", summary: "Theo từng người" };
type View = keyof typeof views;
const adminPath = "/admin/employees/faults";

export function incidentLabel(incident?: string | null) {
  const [kind, id] = (incident ?? "").split("-");
  if (kind === "cod48") return "Chậm nộp COD · Nghiêm trọng (48 giờ)";
  if (kind === "cod24") return "Chậm nộp COD (24 giờ)";
  if (kind === "delivery") return `Lần giao #${id}`;
  if (kind === "PACKING") return "Đóng gói";
  if (kind === "ADVICE") return "Tư vấn";
  if (kind === "PROCESSING") return "Xử lý đơn";
  return "Đối chiếu giao hàng";
}

function ReviewTable({ rows, admin, base, reload }: {
  rows: Fault[]; admin: boolean; base: string; reload: () => void;
}) {
  const [selected, setSelected] = useState<number>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function submit(event: FormEvent<HTMLFormElement>, row: Fault) {
    event.preventDefault();
    const data = new FormData(event.currentTarget, (event.nativeEvent as SubmitEvent).submitter);
    const action = data.get("action");
    if (!action || (action === "REVOKE" && !window.confirm(`Thu hồi lỗi #${row.id}? Trạng thái đơn và kỳ lương đã trả sẽ được giữ nguyên.`))) return;
    setBusy(true);
    setError("");
    try {
      await api(`${base}/${row.id}/${action}`, json("POST", { note: data.get("note") }));
      setSelected(undefined);
      reload();
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }
  const columns = ["Đơn hàng", admin ? "Người liên quan" : "Vai trò", "Mức độ", "Lý do ghi lỗi", "Kết quả", "Thao tác"];
  return <DashboardTable wide label="Lịch sử ghi nhận lỗi" columns={columns}>
    {rows.map(row => {
      const pending = !!row.appealNote && !row.appealResult && !row.revokedAt;
      const canAct = !row.revokedAt && (admin || !row.appealNote);
      return <Fragment key={row.id}>
        <tr>
          <th scope="row">{admin ? <Link className="textlink" href={`/admin/orders/${row.orderId}`}>#{row.orderId}</Link> : `#${row.orderId}`}
            <small>{date.format(new Date(row.createdAt))}</small></th>
          <td>{roles[row.role]}{admin && <small>{row.name || "Khách vãng lai"} {row.userId && `#${row.userId}`}</small>}</td>
          <td>{levels[row.severity ?? "MINOR"]}</td>
          <td>{row.note}{row.appealNote && <small>Khiếu nại · {row.appealNote}</small>}</td>
          <td>{row.revokedAt ? "Đã thu hồi" : pending ? "Chờ xử lý khiếu nại" : row.appealResult ? "Giữ nguyên" : "Đã xác nhận"}
            {row.appealResult && row.appealResult !== row.revokeNote && <small>{row.appealResult}</small>}
            {row.revokedAt && <small>{date.format(new Date(row.revokedAt))} · {row.revokeNote}</small>}</td>
          <td>{canAct ? <button className="chip" disabled={busy} aria-expanded={selected === row.id}
            onClick={() => { setSelected(selected === row.id ? undefined : row.id); setError(""); }}>
            {selected === row.id ? "Đóng" : !admin ? "Khiếu nại" : pending ? "Xử lý" : "Thu hồi"}
          </button> : "—"}</td>
        </tr>
        {selected === row.id && canAct && <tr><td colSpan={columns.length}>
          <form className="dashboard-form" onSubmit={event => void submit(event, row)}>
            <label>{admin ? "Lý do quyết định" : "Nội dung khiếu nại (chỉ gửi một lần cho mỗi lỗi)"}
              <textarea name="note" required maxLength={500} /></label>
            <div className={styles.actions}>
              {admin && pending && <button className="chip" disabled={busy} name="action" value="UPHOLD">Giữ nguyên lỗi</button>}
              <button className="chip" disabled={busy} name="action" value={admin ? "REVOKE" : "appeal"}>
                {admin ? "Thu hồi lỗi" : "Gửi khiếu nại"}
              </button>
            </div>
            {error && <p role="alert" className="error">{error}</p>}
          </form>
        </td></tr>}
      </Fragment>;
    })}
  </DashboardTable>;
}

function PendingTable({ rows }: { rows: PendingFault[] }) {
  return <DashboardTable wide label="Sự cố chờ duyệt" columns={["Đơn hàng", "Sự cố", "Người liên quan", "Nội dung", "Thời điểm"]}>
    {rows.map(row => <tr key={row.id}>
      <th scope="row"><Link className="textlink" href={`/admin/orders/${row.orderId}#order-disputes-heading`}>Xử lý #{row.orderId}</Link></th>
      <td>{incidentLabel(row.incident)}</td>
      <td>{roles[row.role]}<small>{row.name ?? "Khách vãng lai"}</small></td>
      <td>{row.note}</td><td>{date.format(new Date(row.createdAt))}</td>
    </tr>)}
  </DashboardTable>;
}

function Totals({ rows }: { rows: FaultSummary[] }) {
  return <DashboardTable wide label="Thống kê lỗi còn hiệu lực" columns={["Tài khoản", "Vai trò", "Nhẹ", "Nặng", "Nghiêm trọng", "Tổng", "30 ngày qua"]}>
    {rows.map(row => <tr key={row.userId + row.role}>
      <th scope="row">{row.name} · #{row.userId}</th>
      <td>{roles[row.role]}</td><td>{row.minor}</td><td>{row.major}</td><td>{row.critical}</td>
      <td>{row.total}</td><td>{row.recent}<small>{row.role === "CUSTOMER" && row.recent >= 5 ? "Tạm khóa COD" : row.recent >= 3 ? "Cảnh cáo" : ""}</small></td>
    </tr>)}
  </DashboardTable>;
}

export function Faults({ admin = false, guestOrder, initialView = "pending" }: {
  admin?: boolean; guestOrder?: string; initialView?: View;
}) {
  const [view, setView] = useState<View>(admin ? initialView : "history");
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [data, setData] = useState<{ rows: (Fault | PendingFault | FaultSummary)[]; mine?: FaultHistory }>();
  const [error, setError] = useState("");
  const base = admin ? adminPath : guestOrder ? `/guest/orders/${guestOrder}/faults` : "/faults";
  const url = base + (view === "pending" || view === "summary" ? "/" + view : "") + `?page=${page}` + (view === "appeals" ? "&appeals=true" : "");
  useEffect(() => {
    const request = new AbortController();
    setError("");
    setData(undefined);
    void api<FaultHistory | (Fault | PendingFault | FaultSummary)[]>(url, { signal: request.signal })
      .then(result => {
        if (request.signal.aborted) return;
        const rows = Array.isArray(result) ? result : result.items;
        if (page && !rows.length) setPage(page - 1);
        else setData({ rows, mine: Array.isArray(result) ? undefined : result });
      }).catch(e => { if (!request.signal.aborted) setError(message(e)); });
    return () => request.abort();
  }, [url, revision, page]);

  const advanced = usePagedTableFilter("lỗi của tôi", faultFields, base, faultPage, revision);
  const reload = () => setRevision(v => v + 1);
  if (guestOrder && !error && !data?.rows.length) return null;
  const rows = advanced.active ? advanced.rows ?? [] : data?.rows.slice(0, 25);
  return <section className={`dashboard-section ${styles.panel}`}>
    {!admin && <h2>Lỗi và khiếu nại</h2>}
    {admin && <nav className={styles.actions} aria-label="Quản lý lỗi">
      {(Object.keys(views) as View[]).map(key => <button className="chip" key={key} aria-pressed={view === key}
        onClick={() => { setData(undefined); setPage(0); setView(key); reload(); }}>{views[key]}</button>)}
    </nav>}
    {view === "pending" && <p>Chọn đơn để xem bằng chứng và quyết định. Mỗi sự cố chỉ được ghi lỗi cho một người.</p>}
    {view === "summary" && <p>Chỉ tính lỗi còn hiệu lực theo tài khoản và vai trò. Trong 30 ngày, cảnh cáo từ 3 lỗi và tạm khóa COD của khách từ 5 lỗi.</p>}
    {!guestOrder && data?.mine && <p className={data.mine.warning ? styles.warning : undefined}>
      <strong>{data.mine.recent} lỗi trong 30 ngày gần nhất</strong> · {data.mine.codBlocked ? "Tạm khóa COD đến khi còn dưới 5 lỗi." :
        data.mine.warning ? "Bạn đã đạt ngưỡng cảnh cáo. Cảnh cáo tự hết khi còn dưới 3 lỗi có hiệu lực trong 30 ngày gần nhất." : "Cảnh cáo từ 3 lỗi."}
    </p>}
    {!admin && !guestOrder && advanced.control}
    {advanced.active && !rows?.length ? null : error ? <p role="alert" className="error">{error} <button className="chip" onClick={reload}>Thử lại</button></p>
      : !rows ? <p role="status">Đang tải…</p>
      : !rows.length ? <p>{view === "pending" ? "Không có sự cố chờ duyệt." : view === "appeals" ? "Không có khiếu nại chờ xử lý." : "Chưa ghi nhận lỗi."}</p>
      : view === "pending" ? <PendingTable rows={rows as PendingFault[]} />
      : view === "summary" ? <Totals rows={rows as FaultSummary[]} />
      : <ReviewTable rows={rows as Fault[]} admin={admin} base={base} reload={reload} />}
    {advanced.active ? advanced.pager : <DashboardPager label="Phân trang lỗi" page={page} more={(data?.rows.length ?? 0) > 25} onPage={setPage} />}
  </section>;
}
