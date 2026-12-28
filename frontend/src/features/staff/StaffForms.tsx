import { useState, type FormEvent } from "react";
import type { StaffProfile } from "@/types";

import { vietnamToday } from "@/features/delivery/types";
import { PayrollBankField } from "./PayrollBankField";
export type Submit = (path: string, body: unknown, notice: string) => Promise<boolean>;

function offset(date: string, days: number) {
  return new Date(Date.parse(date) + days * 86400000).toISOString().slice(0, 10);
}

const display = (date: string) => date.split("-").reverse().join("/");
const weekdays = ["Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật"];

function ShiftFields() {
  const today = vietnamToday();
  const first = offset(today, 7 + (8 - new Date(today).getUTCDay()) % 7);
  const [date, setDate] = useState(first);
  const monday = offset(date || first, -((new Date(date || first).getUTCDay() + 6) % 7));
  const [selected, setSelected] = useState<number[]>([]);
  return <>
    <h2>Lịch rảnh theo tuần</h2>
    <p>Chọn ít nhất 5 ngày trong tuần, cùng khung giờ Việt Nam. Đăng ký trước thứ Hai của tuần làm ít nhất 7 ngày. Sau khi gửi, bạn không thể sửa hoặc rút lịch.</p>
    <label>Chọn một ngày trong tuần làm việc
      <input type="date" required min={first} value={date} onChange={e => setDate(e.target.value)} />
    </label>
    <strong>Tuần {display(monday)} – {display(offset(monday, 6))} · Hạn đăng ký {display(offset(monday, -7))}</strong>
    <div className="staff-days" role="group" aria-label="Ngày làm việc">
      {weekdays.map((name, i) => {
        const day = offset(monday, i);
        return <label key={i}><input type="checkbox" name="dates" value={day} checked={selected.includes(i)}
          onChange={e => setSelected(e.target.checked ? [...selected, i] : selected.filter(d => d !== i))} />
          {name} {display(day).slice(0, 5)}</label>;
      })}
    </div>
    <span aria-live="polite">Đã chọn {selected.length}/7 ngày{selected.length < 5 && ` · Chọn thêm ít nhất ${5-selected.length} ngày`}</span>
    <div className="staff-fields">
      <label>Bắt đầu<input type="time" name="starts" defaultValue="08:00" required /></label>
      <label>Kết thúc<input type="time" name="ends" defaultValue="17:00" required /></label>
      <label className="staff-wide">Ghi chú ca (nếu có)<input name="note" placeholder="Ví dụ, làm bù cho ca ngày 15/12" maxLength={200} /></label>
    </div>
  </>;
}

function registration(form: HTMLFormElement) {
  const data = new FormData(form);
  const dates = data.getAll("dates");
  if (!dates.length && !data.has("starts")) return undefined;
  if (dates.length < 5) {
    window.alert("Chọn ít nhất 5 ngày làm việc trong tuần.");
    return false;
  }
  if (String(data.get("starts")) >= String(data.get("ends"))) {
    window.alert("Giờ kết thúc phải sau giờ bắt đầu.");
    return false;
  }
  if (!window.confirm("Xác nhận các ngày " + dates.map(d => display(String(d))).join(", ") +
      " từ " + data.get("starts") + " đến " + data.get("ends") + "? Sau khi gửi không thể sửa hoặc rút lịch.")) return false;
  return { dates, starts: data.get("starts"), ends: data.get("ends"), note: data.get("note") };
}

export function AddShift({ submit }: { submit: Submit }) {
  const [open, setOpen] = useState(false);
  return open ? <form className="dashboard-form" onSubmit={async e => {
    e.preventDefault();
    const shift = registration(e.currentTarget);
    if (shift && await submit("/shifts", shift, "Đã đăng ký lịch tuần.")) setOpen(false);
  }}>
    <ShiftFields />
    <div className="dashboard-row-actions">
      <button className="primary">Đăng ký lịch tuần</button>
      <button type="button" className="chip" onClick={() => setOpen(false)}>Hủy</button>
    </div>
  </form> : <button type="button" className="chip" onClick={() => setOpen(true)}>Đăng ký tuần mới</button>;
}

export function AddExtraShift({ name, submit }: { name: string; submit: Submit }) {
  const [open, setOpen] = useState(false);
  const [from, setFrom] = useState(vietnamToday);
  const [to, setTo] = useState(from);
  if (!open) return <button type="button" className="chip" onClick={() => setOpen(true)}>Thêm ca bổ sung</button>;
  return <form className="dashboard-form" onSubmit={async e => {
    e.preventDefault();
    const data = new FormData(e.currentTarget);
    const starts = String(data.get("starts")), ends = String(data.get("ends"));
    if (starts >= ends) return window.alert("Giờ kết thúc phải sau giờ bắt đầu.");
    const dates: string[] = [];
    for (let day = from; day <= to; day = offset(day, 1)) dates.push(day);
    if (!window.confirm(`Thêm ${dates.length} ca cho ${name}, ${dates.map(display).join(", ")} từ ${starts} đến ${ends}? ` +
      "Xác nhận nhân sự đã đồng ý. Ca không chấm công sẽ bị tính là vắng.")) return;
    if (await submit("/shifts", { dates, starts, ends, reason: data.get("reason") }, "Đã thêm ca bổ sung.")) setOpen(false);
  }}>
    <h2>Thêm ca bổ sung</h2>
    <p>Dùng khi cần người gấp, không cần báo trước 7 ngày hay đủ 5 ngày. Mỗi lần thêm tối đa 7 ngày liên tiếp, theo giờ Việt Nam.</p>
    <div className="staff-fields">
      <label>Từ ngày<input type="date" required min={vietnamToday()} value={from} onChange={e => {
        const day = e.target.value;
        setFrom(day);
        if (day && (to < day || to > offset(day, 6))) setTo(day);
      }} /></label>
      <label>Đến ngày<input type="date" required min={from} max={from && offset(from, 6)} value={to} onChange={e => setTo(e.target.value)} /></label>
      <label>Bắt đầu<input type="time" name="starts" defaultValue="08:00" required /></label>
      <label>Kết thúc<input type="time" name="ends" defaultValue="17:00" required /></label>
      <label className="staff-wide">Lý do<input name="reason" required maxLength={200} placeholder="Ví dụ, thiếu người giao đơn trong tuần" /></label>
    </div>
    <div className="dashboard-row-actions">
      <button className="primary">Thêm ca</button>
      <button type="button" className="chip" onClick={() => setOpen(false)}>Hủy</button>
    </div>
  </form>;
}

export function ProfileForm({ profile, submit, cancel }: { profile: StaffProfile; submit: Submit; cancel: () => void }) {
  const data = profile.details;
  function send(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const shift = registration(e.currentTarget);
    if (shift === false) return;
    const dataFields = new FormData(e.currentTarget);
    for (const name of ["dates", "starts", "ends", "note"]) dataFields.delete(name);
    const details = Object.fromEntries(dataFields);
    if (!details.bankName) return;
    void submit("", {
      revision: profile.revision,
      details: {
        ...details,
        position: profile.user.role === "SHIPPER" ? "Giao hàng" : data?.position?.trim() || "Nhân viên",
        accessNote: data?.accessNote,
      },
      shift,
    },
      "Đã gửi hồ sơ. Vui lòng chờ quản trị viên duyệt.");
  }
  return <form className="dashboard-form" onSubmit={send} autoComplete="off">
    <h2>Thông tin cá nhân</h2>
    <div className="staff-fields">
      <label>Ngày sinh<input name="birthDate" type="date" min="1900-01-01" max={vietnamToday()} required defaultValue={data?.birthDate} /></label>
      <label>Căn cước công dân<input name="citizenId" inputMode="numeric" required pattern="[0-9]{12}" title="CCCD phải có đúng 12 chữ số"
        placeholder="12 chữ số" defaultValue={data?.citizenId} /></label>
      <label>Mã số thuế<input name="taxCode" required pattern={"[0-9]{10}|[0-9]{12}|[0-9]{10}\\x2D?[0-9]{3}"} title="Nhập 10, 12 hoặc 13 chữ số. Có thể dùng dấu gạch ngang trước 3 số cuối của mã 13 số."
        placeholder="10, 12 hoặc 13 chữ số" defaultValue={data?.taxCode} /></label>
    </div>
    <h2>Tài khoản nhận lương</h2>
    <div className="staff-fields">
      <PayrollBankField initialName={data?.bankName} />
      <label>Số tài khoản<input name="bankAccount" required inputMode="numeric" pattern="[0-9]{4,32}" maxLength={32} defaultValue={data?.bankAccount} /></label>
      <label className="staff-wide">Tên chủ tài khoản<input name="accountHolder" required maxLength={120} defaultValue={data?.accountHolder} /></label>
    </div>
    {!profile.shifts.length && <ShiftFields />}
    {profile.user.status === "APPROVED" && <p role="alert">Gửi lại hồ sơ sẽ tạm dừng quyền làm việc cho đến khi được duyệt lại.</p>}
    <div className="dashboard-row-actions">
      <button className="primary">Gửi hồ sơ để duyệt</button>
      {data && <button type="button" className="chip" onClick={cancel}>Hủy</button>}
    </div>
  </form>;
}
