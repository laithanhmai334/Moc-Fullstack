"use client";
import Link from "next/link";
import {
  createContext,
  useContext,
  useCallback,
  useEffect,
  useRef,
  useState,
  ReactNode,
} from "react";
import { IdleSessionGuard } from "@/components/auth/IdleSessionGuard";
import { api, ApiError, json } from "@/lib/api";
import type { User, CartLine } from "@/types";
interface Store {
  user: User | null;
  ready: boolean;
  sessionUnavailable: boolean;
  cart: CartLine[];
  cartAddition: number;
  reloadUser: () => Promise<User | null>;
  endSession: () => void;
  logout: () => Promise<void>;
  add: (id: number, quantity?: number) => void;
  setQty: (id: number, n: number) => void;
  clear: () => void;
  notify: (s: string) => void;
}

type Notice = { text: string; cart?: true };

const Context = createContext<Store | null>(null);
export function StoreProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null),
    [ready, setReady] = useState(false),
    [sessionUnavailable, setSessionUnavailable] = useState(false),
    [cart, setCart] = useState<CartLine[]>([]),
    [cartAddition, setCartAddition] = useState(0),
    [notice, setNotice] = useState<Notice | null>(null),
    [noticeHovered, setNoticeHovered] = useState(false),
    [noticeFocused, setNoticeFocused] = useState(false);

  const notify = useCallback((text: string) => {
    setNoticeHovered(false);
    setNoticeFocused(false);
    setNotice(text ? { text } : null);
  }, []);

  const sessionVersion = useRef(0);
  const latestCart = useRef<CartLine[] | null>(null);
  function readCart(): CartLine[] {
    if (latestCart.current !== null) return latestCart.current;
    try {
      const c = JSON.parse(localStorage.getItem("moc-cart-v1") || "[]");
      if (Array.isArray(c))
        return c.filter(
            (x) =>
              x &&
              Number.isSafeInteger(x.productId) &&
              x.productId > 0 &&
              Number.isInteger(x.quantity) &&
              x.quantity > 0 &&
              x.quantity <= 99,
          );
    } catch {}
    return [];
  }
  const reloadUser = useCallback(async () => {
    const version = ++sessionVersion.current;
    setSessionUnavailable(false);
    try {
      const current = await api<User>("/auth/me", { signal: AbortSignal.timeout(15000) }).catch(error => {
        if (error instanceof ApiError && error.status === 401) return null;
        throw error;
      });
      if (version === sessionVersion.current) {
        setUser(current);
        setReady(true);
      }
      return current;
    } catch (error) {
      if (version === sessionVersion.current) setSessionUnavailable(true);
      throw error;
    }
  }, []);
  const endSession = useCallback(() => {
    sessionVersion.current++;
    setUser(null);
    setSessionUnavailable(false);
    setReady(true);
  }, []);
  useEffect(() => {
    void reloadUser().catch(() => {});
    const initial = readCart();
    latestCart.current = initial;
    setCart(initial);
  }, [reloadUser]);
  useEffect(() => {
    if (!notice) return;
    if (notice.cart && (noticeHovered || noticeFocused)) return;
    const t = setTimeout(() => notify(""), notice.cart ? 7000 : 3000);
    return () => clearTimeout(t);
  }, [notice, noticeFocused, noticeHovered, notify]);
  function update(next: CartLine[]) {
    latestCart.current = next;
    setCart(next);
    try { localStorage.setItem("moc-cart-v1", JSON.stringify(next)); } catch {}
  }
  function setQty(id: number, n: number) {
    const cart = readCart();
    update(
      n <= 0
        ? cart.filter((x) => x.productId !== id)
        : cart.map((x) =>
            x.productId === id ? { ...x, quantity: Math.min(99, n) } : x,
          ),
    );
  }
  function add(id: number, quantity = 1) {
    const cart = readCart();
    const line = cart.find((x) => x.productId === id);
    if (!Number.isInteger(quantity) || quantity < 1 || (line?.quantity ?? 0) + quantity > 99) {
      notify("Mỗi sản phẩm chỉ có thể thêm tối đa 99 đơn vị vào giỏ hàng.");
      return;
    }
    if (line) setQty(id, line.quantity + quantity);
    else update([...cart, { productId: id, quantity }]);
    setCartAddition((count) => count + 1);
    setNotice({ text: "Đã thêm vào giỏ hàng", cart: true });
  }
  async function logout() {
    await api("/auth/logout", json("POST", {}));
    endSession();
    notify("Đã đăng xuất");
  }
  const noticeText = notice?.cart
    ? `${notice.text}. Giỏ hàng có ${cart.reduce((sum, line) => sum + line.quantity, 0)} sản phẩm.`
    : notice?.text;

  return (
    <Context.Provider
      value={{
        user,
        ready,
        sessionUnavailable,
        cart,
        cartAddition,
        reloadUser,
        endSession,
        logout,
        add,
        setQty,
        clear: () => update([]),
        notify,
      }}
    >
      <IdleSessionGuard
        userId={user?.id ?? null}
        onExpired={() => {
          endSession();
          notify("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
        }}
      />
      {children}
      <div className="toast-status" role="status">
        {noticeText}
      </div>
      {notice?.cart ? (
        <Link
          className="toast toast-cart"
          href="/cart"
          onNavigate={() => notify("")}
          onPointerEnter={(event) => {
            if (event.pointerType !== "touch") setNoticeHovered(true);
          }}
          onPointerLeave={() => setNoticeHovered(false)}
          onFocus={() => setNoticeFocused(true)}
          onBlur={() => setNoticeFocused(false)}
        >
          <span>{noticeText}</span>
          <span className="toast-action">Xem giỏ hàng <span aria-hidden="true">↗</span></span>
        </Link>
      ) : notice && (
        <div className="toast" aria-hidden="true">{notice.text}</div>
      )}
    </Context.Provider>
  );
}
export function useStore() {
  const store = useContext(Context);
  if (!store) throw Error("Missing StoreProvider");
  return store;
}
