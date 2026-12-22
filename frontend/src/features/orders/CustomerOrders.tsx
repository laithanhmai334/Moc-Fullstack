"use client";

import { LoginLink } from "@/features/auth/LoginLink";
import { useStore } from "@/providers/StoreProvider";
import { OrderDetail } from "./OrderDetail";
import { OrderList } from "./OrderList";

export function CustomerOrderDetail({ id, placed }: { id: string; placed: boolean }) {
  const { user, ready, sessionUnavailable } = useStore();
  if (!ready && !sessionUnavailable) return <p role="status">Đang tải đơn hàng…</p>;
  return <OrderDetail key={user?.id ?? "guest"} id={id} placed={placed} guest={!user} />;
}

export function CustomerOrders() {
  const { user, ready, sessionUnavailable, reloadUser } = useStore();
  if (!ready && !sessionUnavailable) return <p role="status">Đang tải đơn hàng…</p>;
  if (user) return <OrderList key={user.id} />;

  return (
    <>
      {sessionUnavailable && (
        <p className="error" role="alert">
          Không kiểm tra được phiên đăng nhập.{" "}
          <button className="chip" type="button" onClick={() => { void reloadUser().catch(() => {}); }}>
            Thử lại
          </button>
        </p>
      )}
      <OrderList guest />
      {sessionUnavailable && <p><LoginLink className="textlink">Đăng nhập để xem lịch sử mua hàng</LoginLink></p>}
    </>
  );
}
