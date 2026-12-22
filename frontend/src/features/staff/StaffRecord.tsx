"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, json, message } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { StaffProfile } from "@/types";
import { Attendance } from "./Attendance";
import { formatDeliveryDate } from "@/features/delivery/types";
import { ProfileForm, type Submit } from "./StaffForms";
import "./staff.css";

export const roleName = { SHIPPER: "Shipper", EMPLOYEE: "Nhân viên" };
export const statusName = { MISSING: "Chưa khai hồ sơ", PENDING: "Chờ duyệt", APPROVED: "Đủ điều kiện", RETURNED: "Cần bổ sung" };

function Details({ profile, admin }: { profile: StaffProfile; admin: boolean }) {
  const [show, setShow] = useState(admin);
  const d = profile.details!;
  const privateValue = (value: string) => show ? value : "•••• " + value.slice(-4);
  return <>
    <dl className="staff-data">
      <div><dt>Ngày sinh</dt><dd>{formatDeliveryDate(d.birthDate)}</dd></div>
      <div><dt>Căn cước công dân</dt><dd>{privateValue(d.citizenId)}</dd></div>
      <div><dt>Mã số thuế</dt><dd>{privateValue(d.taxCode)}</dd></div>
      <div><dt>Ngân hàng</dt><dd>{d.bankName}</dd></div>
      <div><dt>Số tài khoản</dt><dd>{privateValue(d.bankAccount)}</dd></div>
      <div><dt>Chủ tài khoản</dt><dd>{d.accountHolder}</dd></div>
      <div><dt>Vị trí</dt><dd>{d.position}</dd></div>
    </dl>
    <button type="button" className="chip" onClick={() => setShow(!show)}>{show ? "Ẩn số" : "Xem đầy đủ"}</button>
  </>;
}

function Review({ profile, submit }: { profile: StaffProfile; submit: Submit }) {
  const [feedback, setFeedback] = useState("");
  const approve = profile.user.status === "PENDING";
  if (!approve && profile.user.status !== "APPROVED") return null;
  function decide(accept: boolean) {
    void submit("/review", { approve: accept, feedback, revision: profile.revision },
      accept ? "Đã duyệt hồ sơ và mở quyền làm việc." : "Đã trả hồ sơ để bổ sung.");
  }
  return <div className="dashboard-form">
    <label>Phản hồi (bắt buộc khi trả hồ sơ)
      <input value={feedback} maxLength={500} onChange={e => setFeedback(e.target.value)} />
    </label>
    <div className="dashboard-row-actions">
      {approve && <button className="primary" onClick={() => decide(true)}>Duyệt hồ sơ</button>}
      <button className="chip" disabled={!feedback.trim()} onClick={() => {
        if (approve || window.confirm("Tạm dừng quyền làm việc và trả hồ sơ để bổ sung?")) decide(false);
      }}>{approve ? "Yêu cầu bổ sung" : "Tạm dừng và yêu cầu bổ sung"}</button>
    </div>
  </div>;
}

export function StaffRecord({ adminId }: { adminId?: number }) {
  const path = adminId ? "/admin/staff/" + adminId : "/staff/me";
  const { reloadUser, notify } = useStore();
  const [profile, setProfile] = useState<StaffProfile>();
  const [editing, setEditing] = useState(false);
  const [version, setVersion] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    const request = new AbortController();
    setError("");
    void api<StaffProfile>(path, { signal: request.signal })
      .then(record => {
        if (!request.signal.aborted) {
          setProfile(record);
          if (!adminId) void reloadUser().catch(() => {});
        }
      })
      .catch(e => { if (!request.signal.aborted) setError(message(e)); });
    return () => request.abort();
  }, [path, version, adminId, reloadUser]);

  const submit: Submit = async (suffix, body, notice) => {
    setBusy(true);
    setError("");
    try {
      const saved = await api<StaffProfile>(path + suffix, json(suffix ? "POST" : "PUT", body));
      setProfile(saved);
      if (!suffix) {
        setEditing(false);
        await reloadUser();
      }
      notify(notice);
      return true;
    } catch (e) {
      setError(message(e));
      notify(message(e));
      return false;
    } finally { setBusy(false); }
  };
  const refresh = <button className="chip" type="button" disabled={busy} onClick={() => setVersion(v => v + 1)}>Tải lại</button>;
  if (!profile) return error ? <><p className="error" role="alert">{error}</p>{refresh}</> : <p role="status">Đang tải hồ sơ…</p>;
  const { user, feedback, details } = profile;
  const eligible = user.status === "APPROVED";
  return <div className="staff-record">
    <header className="dashboard-heading">
      <div>
        <h1>{adminId ? user.name : "Hồ sơ & ca làm"}</h1>
        <p>{roleName[user.role]} · {adminId ? user.email : user.name}</p>
      </div>
      <div className="dashboard-row-actions">
        {!editing && refresh}
        {!adminId && eligible && <Link href={user.role === "SHIPPER" ? "/shipper" : "/admin"} className="chip">Vào làm việc →</Link>}
      </div>
    </header>
    <div className="staff-status" role="status">
      <strong>{statusName[user.status]}</strong>
      {feedback && <p>{feedback}</p>}
      {!adminId && !eligible && <p>{user.status === "PENDING"
        ? "Hồ sơ đã gửi. Bấm Tải lại để kiểm tra kết quả duyệt."
        : "Hoàn tất thông tin và đăng ký ít nhất 5 ngày trong tuần làm việc đầu tiên. Bạn có thể làm việc sau khi quản trị viên duyệt hồ sơ."}</p>}
      {adminId && <p>{profile.shifts.length} ca đã đăng ký · {user.leaveRequests} đơn nghỉ chờ duyệt</p>}
      {profile.reviewedAt && <p>Đã xét duyệt lúc {new Date(profile.reviewedAt).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}</p>}
    </div>
    {error && <p role="alert" className="error">{error}</p>}
    <fieldset disabled={busy} className="staff-body">
      {!adminId && (!details || editing) ? <ProfileForm profile={profile} submit={submit} cancel={() => setEditing(false)} /> :
        details && <>
          <Details profile={profile} admin={!!adminId} />
          {!adminId && <button type="button" className="chip" onClick={() => setEditing(true)}>Chỉnh sửa hồ sơ</button>}
          {adminId && <Review key={profile.revision} profile={profile} submit={submit} />}
        </>}
      {details && !editing && <Attendance profile={profile} admin={!!adminId} submit={submit} />}
    </fieldset>
  </div>;
}
