"use client";

import { useEffect, useState } from "react";
import { api, message } from "@/lib/api";
import type { IncomingParcel, ParcelHistory, ParcelMeeting, ShipperOptions } from "@/types";
import { type Delivery, formatTime } from "./types";

const states: Record<string,string> = {
  AT_WAREHOUSE: "Hàng tại kho", WITH_SHIPPER: "Shipper đang giữ hàng",
  RETURN_REQUESTED: "Cần trả hàng về kho", RETURN_PENDING: "Chờ kho kiểm nhận",
  TRANSFER_PENDING: "Đang bàn giao trực tiếp", LOST: "Đã xác nhận thất lạc",
  DAMAGED: "Hàng hư hỏng", DELIVERED: "Khách đã nhận hàng",
};
const actions: Record<string,string> = {
  RETURN: "Yêu cầu trả kho", RETURNED: "Tôi đã trả hàng cho kho", RECEIVE: "Kho đã nhận đủ hàng nguyên vẹn",
  TRANSFER: "Bàn giao cho shipper khác", RELEASE: "Tôi đã bàn giao kiện hàng",
  ACCEPT: "Tôi đã kiểm tra và nhận đủ hàng", APPROVE: "Duyệt chuyển quyền giao hàng",
  REVOKE: "Hủy bàn giao · Shipper cũ đã giữ lại hàng", EXTEND: "Gia hạn giao hàng",
  EXPLAIN: "Gửi giải trình", LOST: "Xác nhận thất lạc", DAMAGED: "Ghi nhận hư hỏng hoặc thiếu hàng",
  RECOVER: "Kho đã thu hồi và kiểm đủ hàng nguyên vẹn",
  PROPOSE_MEETING: "Đề xuất hoặc đổi điểm hẹn", CONFIRM_MEETING: "Đồng ý điểm hẹn",
  CHANGE_MEETING: "Đề nghị đổi điểm hẹn",
};

function MeetingSummary({ meeting }: { meeting?: ParcelMeeting | null }) {
  if (!meeting?.location) return <p>Chờ shipper đang giữ hàng đề xuất địa điểm và thời gian bàn giao.</p>;
  return <div aria-live="polite">
    <p><strong>Điểm hẹn:</strong> {meeting.location}</p>
    {meeting.at && <p><strong>Thời gian:</strong> {new Date(meeting.at).toLocaleString("vi-VN",{timeZone:"Asia/Ho_Chi_Minh"})} (giờ Việt Nam)</p>}
    <p>{meeting.confirmed ? "Shipper nhận hàng đã đồng ý điểm hẹn."
      : meeting.changeNote ? "Cần shipper đang giữ hàng đề xuất lại điểm hẹn." : "Chờ shipper nhận hàng đồng ý điểm hẹn."}</p>
    {meeting.changeNote && <p><strong>Đề nghị thay đổi:</strong> {meeting.changeNote}</p>}
  </div>;
}

function IncomingParcelCard({ row, refresh }: { row: IncomingParcel; refresh: () => Promise<void> }) {
  const [error,setError]=useState("");
  const [busy,setBusy]=useState(false);
  const [changing,setChanging]=useState(false);
  const submit=async(action:string,note="")=>{
    setBusy(true); setError("");
    const body=new FormData();
    body.set("action",action); body.set("revision",String(row.revision)); body.set("note",note);
    try {
      await api("/shipper/parcels/"+row.orderId,{method:"POST",body});
      setChanging(false);
      await refresh();
    } catch(e) {
      setError(message(e));
      await refresh();
    } finally { setBusy(false); }
  };
  return <section className="parcel-panel">
    <h3>Tiếp nhận đơn #{row.orderId} từ {row.from}</h3>
    <p>{row.note}</p>
    {row.accepted ? <p>Đã nhận hàng. Chờ admin duyệt trước khi giao.</p>
      : row.released ? <button disabled={busy} onClick={()=>void submit("ACCEPT")}>{actions.ACCEPT}</button>
      : <>
        <MeetingSummary meeting={row.meeting}/>
        {row.meeting?.location && <>
          <div className="parcel-meeting-actions">
            {!row.meeting.confirmed && !row.meeting.changeNote &&
              <button disabled={busy} onClick={()=>void submit("CONFIRM_MEETING")}>{actions.CONFIRM_MEETING}</button>}
            <button type="button" disabled={busy} aria-expanded={changing} onClick={()=>setChanging(!changing)}>
              {actions.CHANGE_MEETING}
            </button>
          </div>
          {changing && <form className="delivery-form" onSubmit={e=>{
            e.preventDefault();
            const body=new FormData(e.currentTarget);
            void submit("CHANGE_MEETING",String(body.get("note")??""));
          }}>
            <label>Lý do và địa điểm hoặc thời gian phù hợp<textarea name="note" required maxLength={500}/></label>
            <button disabled={busy}>Gửi đề nghị thay đổi</button>
          </form>}
          {row.meeting.confirmed && <p>Đến điểm hẹn và chờ shipper cũ gửi ảnh bàn giao, sau đó xác nhận nhận đủ hàng.</p>}
        </>}
      </>}
    {error && <p role="alert">{error}</p>}
  </section>;
}

export const awaitingReturn = (d: Delivery) => d.custody === "RETURN_REQUESTED" || d.custody === "RETURN_PENDING";
export const cancelledLabel = (d: Delivery) => awaitingReturn(d) ? "Đã hủy đơn · " + states[d.custody!] : "Đã hủy đơn";

export function parcelLabel(d: Delivery) {
  if (d.custody && !["AT_WAREHOUSE","DELIVERED","WITH_SHIPPER"].includes(d.custody)) return states[d.custody];
  if (d.custody === "WITH_SHIPPER" && d.status === "FAILED") return "Giao thất bại · Shipper giữ hàng";
  if (d.custody === "WITH_SHIPPER" && d.status === "ASSIGNED") return "Chờ giao lại · Shipper giữ hàng";
  if ((d.alertStage ?? 0) >= 3) return "Đang giao · Quá hạn";
}

export function IncomingParcels({ revision }: { revision: number }) {
  const [rows,setRows] = useState<IncomingParcel[]>([]);
  const [error,setError] = useState("");
  const refresh=async()=>{
    try { setRows(await api<IncomingParcel[]>("/shipper/parcels")); setError(""); }
    catch(e) { setError(message(e)); }
  };
  useEffect(() => {
    let active = true;
    const load = () => api<IncomingParcel[]>("/shipper/parcels")
      .then(data => { if (active) setRows(data); })
      .catch(e => { if (active) setError(message(e)); });
    void load();
    const timer = setInterval(load,15000);
    return () => { active=false; clearInterval(timer); };
  },[revision]);
  return <div id="tiep-nhan">
    {error && <p role="alert">{error}</p>}
    {rows.map(row => <IncomingParcelCard key={row.orderId} row={row} refresh={refresh}/>)}
  </div>;
}

export function ParcelPanel({ delivery:d, admin=false, onChange }: {
  delivery:Delivery; admin?:boolean; onChange:(d:Delivery)=>void;
}) {
  const [choice,choose]=useState("");
  const [history,setHistory]=useState<ParcelHistory[]>([]);
  const [options,setOptions]=useState<ShipperOptions>();
  const [instruction,setInstruction]=useState("");
  const [meeting,setMeeting]=useState<ParcelMeeting>();
  const [query,setQuery]=useState("");
  const [error,setError]=useState("");
  const [busy,setBusy]=useState(false);
  const path=(admin?"/admin":"/shipper")+"/parcels/"+d.orderId;
  const state=d.custody;
  useEffect(()=>{
    if(state!=="TRANSFER_PENDING") { setMeeting(undefined); return; }
    let active=true;
    const load=()=>api<ParcelMeeting>(path+"/meeting").then(data=>{if(active)setMeeting(data);})
      .catch(e=>{if(active)setError(message(e));});
    void load();
    const timer=setInterval(()=>{
      void load();
      void api<Delivery>("/orders/"+d.orderId+"/delivery").then(data=>{if(active)onChange(data);})
        .catch(e=>{if(active)setError(message(e));});
    },15000);
    return ()=>{active=false;clearInterval(timer);};
  },[path,state,d.orderId,d.parcelRevision,onChange]);
  useEffect(()=>{
    let active=true;
    if (admin) void api<ParcelHistory[]>(path).then(data=>{if(active)setHistory(data);})
      .catch(e=>{if(active)setError(message(e));});
    else if (state==="TRANSFER_PENDING" || state==="RETURN_REQUESTED")
      void api<{instruction:string}>(path).then(data=>{if(active)setInstruction(data.instruction);})
        .catch(e=>{if(active)setError(message(e));});
    return ()=>{active=false;};
  },[admin,path,d.parcelRevision,state]);
  useEffect(()=>{
    if(choice!=="TRANSFER") return;
    const request=new AbortController();
    const timer=setTimeout(()=>{
      void api<ShipperOptions>("/admin/orders/"+d.orderId+"/delivery/candidates?q="+encodeURIComponent(query),
        {signal:request.signal}).then(setOptions).catch(e=>{if(!request.signal.aborted)setError(message(e));});
    },250);
    return ()=>{clearTimeout(timer);request.abort();};
  },[choice,d.orderId,query]);
  if (!state) return null;
  const choices:string[]=[];
  if (d.orderStatus==="SHIPPING" || d.orderStatus==="CONFIRMED") {
    if(admin) {
      if(state==="WITH_SHIPPER") {
        if(d.dueAt) choices.push("EXTEND");
        choices.push("RETURN","TRANSFER");
      }
      if(state==="RETURN_PENDING") choices.push("RECEIVE");
      if(state==="TRANSFER_PENDING") {
        if(d.accepted) choices.push("APPROVE");
        choices.push("REVOKE");
      }
      if(["WITH_SHIPPER","RETURN_REQUESTED","RETURN_PENDING"].includes(state)) choices.push("DAMAGED","LOST");
      if(["DAMAGED","LOST"].includes(state)) choices.push("RECOVER");
    } else {
      if(state==="RETURN_REQUESTED") choices.push("RETURNED");
      if(state==="TRANSFER_PENDING" && !d.released) {
        choices.push("PROPOSE_MEETING");
        if(meeting?.confirmed) choices.push("RELEASE");
      }
      if(d.dueAt && d.alertStage && !d.explained) choices.push("EXPLAIN");
    }
  } else if (!admin && d.orderStatus==="CANCELLED" && state==="RETURN_REQUESTED") choices.push("RETURNED");
  const candidates=options?.shippers.filter(s=>s.id!==d.shipperId && !s.codBlocked);
  return <section className="parcel-panel" aria-label="Quản lý kiện hàng">
    <h3>{states[state]}</h3>
    {d.dueAt && <p>Hạn giao của shipper · <strong>{formatTime(d.dueAt)}</strong></p>}
    {!!d.alertStage && <p role="status" className="delivery-warning">{[
      "", "Còn tối đa 2 giờ để giao.", "Còn tối đa 1 giờ để giao.", "Đã quá hạn giao.",
      "Quá hạn 30 phút chưa giải trình. Tạm ngưng nhận đơn mới.",
    ][d.alertStage]}</p>}
    {!admin && state === "WITH_SHIPPER" && d.status === "OUT_FOR_DELIVERY" && (d.alertStage ?? 0) >= 3 && !d.explained &&
      <p>Bạn vẫn có thể xác nhận giao thành công bên dưới khi đã giao hàng. Chỉ quản trị viên có thể hủy đơn đang giao.</p>}
    {d.explained && <p>Đã gửi giải trình.</p>}
    {instruction && <p>{instruction}</p>}
    {state==="TRANSFER_PENDING" && <>
      {(!d.released || meeting?.location) && <MeetingSummary meeting={meeting}/>}
      {(d.released || meeting?.confirmed) && <p>{d.accepted ? "Hai bên đã xác nhận. Chờ admin duyệt."
        : d.released ? "Chờ shipper mới xác nhận nhận hàng." : "Đã thống nhất điểm hẹn. Shipper đang giữ hàng gửi ảnh khi bàn giao thực tế."}</p>}
    </>}
    {admin && history.length>0 && <details open={state==="TRANSFER_PENDING"}>
      <summary>Nhật ký kiện hàng ({history.length})</summary>
      {history.map(h=><p key={h.id}><strong>{actions[h.action]}</strong> · {formatTime(h.at)}<br/>
        {h.actor} · {h.holder}{h.target && " → "+h.target} · {h.note}{" "}
        {h.photo && <a target="_blank" rel="noreferrer" href={"/api"+path+"/photo/"+h.id}>Xem ảnh bàn giao</a>}
      </p>)}
    </details>}
    {choices.length>0 && <form className="delivery-form" onSubmit={async e=>{
      e.preventDefault();
      const body=new FormData(e.currentTarget);
      if(choice==="PROPOSE_MEETING") {
        body.set("meetingAt",String(body.get("meetingAt"))+":00+07:00");
      }
      body.set("revision",String(d.parcelRevision));
      setError(""); setBusy(true);
      try {
        await api(path,{method:"POST",body});
        onChange(await api<Delivery>("/orders/"+d.orderId+"/delivery"));
        choose("");
      } catch(err) { setError(message(err)); } finally { setBusy(false); }
    }}>
      <label>Thao tác với kiện hàng<select required name="action" value={choice} onChange={e=>{choose(e.target.value);setError("");}}>
        <option value="">Chọn thao tác</option>
        {choices.map(c=><option key={c} value={c}>{actions[c]}</option>)}
      </select></label>
      {choice==="TRANSFER" && <>
        <label>Tìm shipper<input value={query} onChange={e=>{setOptions(undefined);setQuery(e.target.value);}} maxLength={100}/></label>
        <label>Người tiếp nhận<select name="target" required defaultValue="">
          <option value="">{!options?"Đang tìm…":candidates?.length?"Chọn shipper":"Không có shipper đủ điều kiện"}</option>
          {candidates?.map(s=><option key={s.id} value={s.id}>{s.name} · #{s.id} · {s.hours}</option>)}
        </select></label>
      </>}
      {choice==="EXTEND" && <label>Gia hạn thêm (phút)<input name="minutes" type="number" min={15} max={1440} defaultValue={60} required/></label>}
      {choice==="PROPOSE_MEETING" && <>
        <label>Địa điểm bàn giao<input name="location" required maxLength={300} defaultValue={meeting?.location??""}/></label>
        <label>Thời gian bàn giao (giờ Việt Nam)<input name="meetingAt" type="datetime-local" required/></label>
        <p>Shipper mới cần đồng ý điểm hẹn này trước khi hai bên bàn giao. Mỗi lần đổi điểm hẹn đều cần xác nhận lại.</p>
      </>}
      {choice==="RELEASE" && <label>Ảnh bàn giao kiện hàng<input name="photo" type="file" accept="image/jpeg,image/png" required/></label>}
      {choice && (admin || choice==="EXPLAIN") && <label>{choice==="TRANSFER"?"Lý do điều chuyển và lưu ý cho hai shipper":"Lý do hoặc ghi chú kiểm tra"}
        <textarea key={choice} required name="note" maxLength={500}/></label>}
      {choice && <button className="primary" disabled={busy}>{actions[choice]}</button>}
    </form>}
    {error && <p role="alert">{error}</p>}
  </section>;
}
