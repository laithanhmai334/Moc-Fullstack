"use client";
import { useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError, json, message, resetCsrfToken } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { Order, User } from "@/types";
import { GuestOrderClaimDialog, findGuestOrders } from "@/features/orders/GuestOrderClaimDialog";
export function AuthForm({ returnTo, startInRegisterMode = false }: { returnTo?: string; startInRegisterMode?: boolean }) {
  const [register, setRegister] = useState(startInRegisterMode),
    [requiresOtp, setRequiresOtp] = useState(false),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  const [guestOrders, setGuestOrders] = useState<Order[]>([]);
  const router = useRouter(),
    { reloadUser, notify } = useStore();
  const guestOrderId = returnTo?.match(/^\/guest-order\/(\d+)$/)?.[1];

  function continueToStore(claimed: number[]) {
    router.replace(
      guestOrderId && claimed.some(id => String(id) === guestOrderId)
        ? `/orders/${guestOrderId}`
        : returnTo ?? (claimed.length ? "/orders" : "/profile"),
    );
  }
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const f = new FormData(e.currentTarget);
    try {
      resetCsrfToken();
      await api<User>(
        "/auth/" + (register ? "register" : "login"),
        json("POST", Object.fromEntries(f)),
      );
      const user = await reloadUser();
      if (!user) throw new Error("Không lưu được phiên đăng nhập. Hãy kiểm tra trình duyệt có cho phép cookie và truy cập bằng HTTPS nếu đang dùng đường dẫn công khai.");
      if (user.role === "CUSTOMER") {
        try {
          const orders = await findGuestOrders(guestOrderId);
          if (orders.length) {
            setGuestOrders(orders);
            return;
          }
        } catch {
          notify("Chưa kiểm tra được đơn đặt khi chưa đăng nhập.");
        }
        continueToStore([]);
      } else {
        router.replace(returnTo ?? (user.role === "ADMIN" ? "/admin" : "/shipper"));
      }
    } catch (e) {
      if (e instanceof ApiError && e.status === 428) setRequiresOtp(true);
      setError(message(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="form-card">
      <span className="eyebrow">WELCOME TO MỘC</span>
      <h2>{register ? "Tạo tài khoản" : "Chào bạn trở lại."}</h2>
      <form method="post" onSubmit={submit} className="form-stack">
        {register && (
          <label>
            Họ tên
            <input name="name" required maxLength={100} autoComplete="name" />
          </label>
        )}
        <label>
          Email
          <input
            name="email"
            type="email"
            required
            maxLength={254}
            autoComplete="email"
          />
        </label>
        <label>
          Mật khẩu
          <input
            name="password"
            type="password"
            required
            minLength={register ? 8 : 1}
            maxLength={72}
            autoComplete={register ? "new-password" : "current-password"}
          />
        </label>
        {!register && requiresOtp && (
          <label>
            Mã xác thực
            <input name="otp" inputMode="numeric" autoComplete="one-time-code" required pattern="[0-9]{6}" maxLength={6} autoFocus />
          </label>
        )}
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        <button className="primary" disabled={busy || guestOrders.length > 0}>
          {busy ? "Đang xử lý…" : register ? "Đăng ký" : "Đăng nhập"}
        </button>
      </form>
      <button
        className="text-button"
        disabled={busy || guestOrders.length > 0}
        onClick={() => {
          setRegister(!register);
          setRequiresOtp(false);
          setError("");
        }}
      >
        {register ? "Đã có tài khoản? Đăng nhập" : "Chưa có tài khoản? Đăng ký"}
      </button>
      {guestOrders.length > 0 && (
        <GuestOrderClaimDialog orders={guestOrders} onContinue={continueToStore} />
      )}
    </div>
  );
}
