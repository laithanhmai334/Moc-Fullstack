"use client";

import { useEffect, useRef, useState } from "react";
import { api, ApiError, message, money, resetCsrfToken } from "@/lib/api";
import type { Order } from "@/types";

export async function findGuestOrders(guestOrderId?: string): Promise<Order[]> {
  const orders: Order[] = [];
  const limit = 100;
  const signal = AbortSignal.timeout(10000);
  const params = new URLSearchParams({ limit: String(limit) });
  for (;;) {
    const page = await api<Order[]>(`/guest/orders?${params}`, { signal });
    orders.push(...page);
    if (page.length < limit) break;
    params.set("before", String(page[page.length - 1].id));
  }

  // Older receipt cookies were scoped to the individual order endpoint.
  if (guestOrderId && !orders.some(order => String(order.id) === guestOrderId)) {
    try {
      orders.push(await api<Order>(`/guest/orders/${guestOrderId}`, { signal }));
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 404)) throw error;
    }
  }
  return orders;
}

export function GuestOrderClaimDialog({ orders, onContinue }: {
  orders: Order[];
  onContinue: (claimed: number[]) => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [remaining, setRemaining] = useState(orders);
  const [claimed, setClaimed] = useState<number[]>([]);
  const [busy, setBusy] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);

  function finish(ids: number[]) {
    setLeaving(true);
    onContinue(ids);
  }

  async function claimOrders() {
    setBusy(true);
    setError("");
    resetCsrfToken();
    const linked = [...claimed];
    try {
      for (const order of remaining) {
        await api<void>(`/guest/orders/${order.id}/claim`, {
          method: "POST",
          signal: AbortSignal.timeout(15000),
        });
        linked.push(order.id);
        setClaimed([...linked]);
        setRemaining(current => current.filter(item => item.id !== order.id));
      }
      finish(linked);
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <dialog ref={dialog} className="guest-claim-dialog" aria-labelledby="guest-claim-title"
      aria-describedby="guest-claim-description" onCancel={event => {
        event.preventDefault();
        if (!busy && !leaving) finish(claimed);
      }}>
      <h2 id="guest-claim-title">Thêm đơn vào tài khoản?</h2>
      <p id="guest-claim-description">Bạn có {remaining.length} đơn đặt khi chưa đăng nhập trên trình duyệt này.</p>
      <ul className="guest-claim-orders" aria-label="Đơn có thể thêm">
        {remaining.map(order => (
          <li key={order.id}>
            <strong>Đơn #{order.id}</strong>
            <time dateTime={order.createdAt}>{new Date(order.createdAt).toLocaleDateString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}</time>
            <span>{money(order.total)}</span>
          </li>
        ))}
      </ul>
      {claimed.length > 0 && <p role="status">Đã thêm {claimed.length} đơn vào tài khoản.</p>}
      {error && <p className="error" role="alert">{error}</p>}
      <div className="guest-claim-actions">
        <button className="chip" type="button" autoFocus disabled={busy || leaving}
          onClick={() => finish(claimed)}>Để sau</button>
        <button className="primary" type="button" disabled={busy || leaving} onClick={() => void claimOrders()}>
          {busy ? "Đang thêm đơn…" : error ? "Thử lại" : "Thêm vào tài khoản"}
        </button>
      </div>
    </dialog>
  );
}
