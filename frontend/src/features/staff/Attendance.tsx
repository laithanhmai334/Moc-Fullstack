import { useEffect, useState } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import type { StaffProfile, StaffShift } from "@/types";
import { vietnamToday, formatDeliveryDate } from "@/features/delivery/types";
import { AddExtraShift, AddShift, type Submit } from "./StaffForms";

const time = (value?: string | null) => value ? new Date(value).toLocaleTimeString("vi-VN", {
  timeZone: "Asia/Ho_Chi_Minh", hour: "2-digit", minute: "2-digit",
}) : "—";
const leaveText = { PENDING: "Chờ duyệt nghỉ · Ca vẫn có hiệu lực", APPROVED: "Nghỉ phép", REJECTED: "Từ chối nghỉ" };
const duration = (minutes: number) => Math.floor(minutes / 60) + " giờ " + minutes % 60 + " phút";
const epoch = (s: StaffShift, t: string) => Date.parse(s.date + "T" + t + "+07:00");

export function Attendance({ profile, admin, submit }: { profile: StaffProfile; admin: boolean; submit: Submit }) {
  const [month, setMonth] = useState(() => {
    const current = vietnamToday().slice(0, 7);
    if (admin && (profile.user.leaveRequests || profile.user.status === "PENDING")) return "";
    return profile.shifts.some(s => s.date.startsWith(current)) ? current : "";
  });
  const [now, setNow] = useState(Date.now);
  const [request, setRequest] = useState<number>();
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 15000);
    return () => clearInterval(timer);
  }, []);
  const shifts = profile.shifts.filter(s => !month || s.date.startsWith(month));
  const worked = shifts.reduce((sum, s) => sum + (s.workedMinutes ?? 0), 0);
  const late = shifts.reduce((sum, s) => sum + s.lateMinutes, 0);
  const leave = shifts.filter(s => s.leaveStatus === "APPROVED").length;
  const sorted = [...shifts].sort((a,b) => {
    const priority = (s: StaffShift) => admin && s.leaveStatus === "PENDING" ? 0 :
      s.clockIn && !s.clockOut ? 1 : epoch(s, s.ends) > now ? 2 : 3;
    return priority(a) - priority(b) || (priority(a) === 3 ? b.date.localeCompare(a.date) : a.date.localeCompare(b.date));
  });

  const submitShift: Submit = async (...args) => {
    const success = await submit(...args);
    if (success) setMonth("");
    return success;
  };

  function actions(s: StaffShift) {
    const path = "/shifts/" + s.id;
    if (admin) return s.leaveStatus === "PENDING" ? <div className="dashboard-row-actions">
      <button className="chip" onClick={() => void submit(path + "/leave", { approve: true }, "Đã duyệt nghỉ phép.")}>Duyệt nghỉ</button>
      <button className="chip" onClick={() => void submit(path + "/leave", { approve: false }, "Đã từ chối đơn nghỉ.")}>Từ chối</button>
    </div> : "—";
    if (s.clockOut || s.leaveStatus === "APPROVED" ) return "—";
    if (s.clockIn) return <button className="chip" onClick={() => void submit(path + "/out", {}, "Đã chấm ra.")}>Chấm ra</button>;
    if (epoch(s,s.ends) <= now) return "Đã hết ca";
    return <div className="dashboard-row-actions">
      {profile.user.status === "APPROVED" && epoch(s,s.starts) <= now &&
        <button className="chip" onClick={() => void submit(path + "/in", {}, "Đã chấm vào.")}>Chấm vào</button>}
      {!s.leaveStatus && (request === s.id ? <form onSubmit={async e => {
        e.preventDefault();
        const reason = new FormData(e.currentTarget).get("reason");
        if (await submit(path + "/leave", { reason }, "Ca vẫn có hiệu lực đến khi được duyệt nghỉ. Chấm vào sẽ hủy đơn đang chờ.")) setRequest(undefined);
      }}>
        <label>Lý do nghỉ<input name="reason" maxLength={300} required /></label>
        <button className="chip">Gửi</button>
        <button className="chip" type="button" onClick={() => setRequest(undefined)}>Hủy</button>
      </form> : <button className="chip" onClick={() => setRequest(s.id)}>Xin nghỉ</button>)}
    </div>;
  }

  return <section className="dashboard-section">
    <h2>Ca làm & chấm công</h2>
    {!admin && <AddShift submit={submitShift} />}
    {admin && profile.user.status === "APPROVED" && <AddExtraShift name={profile.user.name} submit={submitShift} />}
    <div className="dashboard-toolbar">
      <label>Tháng làm việc<input value={month} onChange={e => setMonth(e.target.value)} type="month" /></label>
      <button className="chip" onClick={() => setMonth("")}>Tất cả các tháng</button>
    </div>
    <p>Đã làm <strong>{duration(worked)}</strong> · Đi trễ <strong>{late} phút</strong> · Nghỉ phép <strong>{leave} ca</strong></p>
    <DashboardTable wide label="Lịch làm việc theo giờ Việt Nam" columns={["Ngày làm", "Khung giờ", "Vào / Ra", "Thời gian làm", "Nghỉ phép", "Thao tác"]}>
      {sorted.map(s => <tr key={s.id}>
        <th scope="row">{formatDeliveryDate(s.date)}{s.addedBy && <small>Ca bổ sung · {s.addedBy} thêm</small>}{s.note && <small>{s.note}</small>}</th>
        <td>{s.starts.slice(0,5)} – {s.ends.slice(0,5)}</td>
        <td>{time(s.clockIn)} / {time(s.clockOut)}{s.lateMinutes > 0 && <small>Trễ {s.lateMinutes} phút</small>}</td>
        <td>{s.workedMinutes != null ? duration(s.workedMinutes) : "—"}</td>
        <td>{s.leaveStatus ? leaveText[s.leaveStatus] : "—"}{s.leaveReason && <small>{s.leaveReason}</small>}</td>
        <td>{actions(s)}</td>
      </tr>)}
      {!sorted.length && <tr><td colSpan={6}>Chưa có ca trong thời gian này.</td></tr>}
    </DashboardTable>
  </section>;
}
