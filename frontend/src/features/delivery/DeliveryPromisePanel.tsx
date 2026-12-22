"use client";
import { useEffect, useState } from "react";
import { deliveryRequest } from "./api";

type PromiseInfo = {
  eta_from?: string | null;
  promised_date?: string | null;
  revised_eta?: string | null;
  revision_reason?: string | null;
  expires_at?: string | null;
  redeemed_order_id?: number | null;
  claimable?: boolean;
  attempts?: { attempted_at: string; note: string; outcome: string }[];
};
const date = (value: string) => value.slice(0, 10).split("-").reverse().join("/");
function voucherOpeningDay(promisedDate: string) {
  const day = new Date(promisedDate.slice(0, 10) + "T00:00:00Z");
  day.setUTCDate(day.getUTCDate() + 1);
  return date(day.toISOString());
}

const outcomes: Record<string,string> = {
  DELIVERED: "Đã giao", FAILED: "Giao thất bại",
  CUSTOMER_RESCHEDULED: "Khách hẹn giao lại", CUSTOMER_UNREACHABLE: "Không liên hệ được khách",
  CUSTOMER_REFUSED: "Khách từ chối nhận hàng",
  SHIPPER_PICKUP_UNABLE: "Shipper không lấy được hàng",
};
export function DeliveryPromisePanel({ orderId }: { orderId: number }) {
  const [info, setInfo] = useState<PromiseInfo>({});
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const path = `/orders/${orderId}`;
  useEffect(() => {
    let active = true;
    deliveryRequest<PromiseInfo>(path + "/delivery-promise")
      .then(value => { if (active) setInfo(value); })
      .catch(e => { if (active) setError(e.message); });
    return () => { active = false; };
  }, [path]);
  async function claim() {
    setBusy(true);
    setError("");
    try {
      setInfo(await deliveryRequest<PromiseInfo>(path + "/late-voucher", { method: "POST" }));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  return <>
    {info.promised_date && <section aria-label="Lịch giao hàng">
      <p>Dự kiến giao <strong>{info.revised_eta ? date(info.revised_eta) : `${date(info.eta_from ?? info.promised_date)} – ${date(info.promised_date)}`}</strong></p>
      <p>Cam kết giao hết ngày {date(info.promised_date)} (giờ Việt Nam)</p>
      {!info.expires_at && <p>
        Có thể nhận voucher giao trễ 15.000 ₫ từ <strong>00:00 ngày {voucherOpeningDay(info.promised_date)}</strong> (giờ Việt Nam), nếu đơn đủ điều kiện. Hệ thống xét theo hạn cam kết ban đầu.
      </p>}
      {info.revision_reason && <p>Lý do đổi lịch · {info.revision_reason}</p>}
      {info.attempts?.map((attempt, index) => <p key={index}>
        {new Date(attempt.attempted_at).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })} · {outcomes[attempt.outcome]} · {attempt.note}
      </p>)}
      {info.claimable && <button type="button" disabled={busy} onClick={() => void claim()}>Nhận voucher giao trễ 15.000 ₫</button>}
      {info.expires_at && <p>{info.redeemed_order_id ? "Voucher đã dùng" : `Voucher 15.000 ₫ · Hết hạn ${new Date(info.expires_at).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}`}</p>}
    </section>}
    {error && <p role="alert">{error}</p>}
  </>;
}
