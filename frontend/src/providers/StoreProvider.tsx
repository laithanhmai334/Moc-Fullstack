"use client";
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
  reloadUser: () => Promise<User | null>;
  endSession: () => void;
  logout: () => Promise<void>;
  add: (id: number) => void;
  setQty: (id: number, n: number) => void;
  clear: () => void;
  notice: string;
  notify: (s: string) => void;
}
const Context = createContext<Store | null>(null);
export function StoreProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null),
    [ready, setReady] = useState(false),
    [sessionUnavailable, setSessionUnavailable] = useState(false),
    [cart, setCart] = useState<CartLine[]>([]),
    [notice, notify] = useState("");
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
    const t = setTimeout(() => notify(""), 3000);
    return () => clearTimeout(t);
  }, [notice]);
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
  function add(id: number) {
    const cart = readCart();
    const line = cart.find((x) => x.productId === id);
    if (line) setQty(id, line.quantity + 1);
    else update([...cart, { productId: id, quantity: 1 }]);
    notify("Đã thêm vào giỏ hàng");
  }
  async function logout() {
    await api("/auth/logout", json("POST", {}));
    endSession();
    notify("Đã đăng xuất");
  }
  return (
    <Context.Provider
      value={{
        user,
        ready,
        sessionUnavailable,
        cart,
        reloadUser,
        endSession,
        logout,
        add,
        setQty,
        clear: () => update([]),
        notice,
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
      {notice && (
        <div className="toast" role="status" style={{ display: "block" }}>
          {notice}
        </div>
      )}
    </Context.Provider>
  );
}
export function useStore() {
  const store = useContext(Context);
  if (!store) throw Error("Missing StoreProvider");
  return store;
}
