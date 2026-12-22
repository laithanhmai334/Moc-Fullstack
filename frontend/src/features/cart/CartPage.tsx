"use client";

import { QuantityPicker } from "@/components/catalog/QuantityPicker";
import type { PaymentOptions } from "@/types";

import Link from "next/link";
import { LoginLink } from "@/features/auth/LoginLink";
import { useRouter } from "next/navigation";
import { useEffect, useMemo, useRef, useState, type FormEvent } from "react";
import { api, json, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { CheckoutShipping, Order, Product } from "@/types";

type Availability = Pick<Product, "id" | "name" | "price" | "stock">;
type Quote = { items: Order["items"]; subtotal: number; discount: number; total: number; minDays: number; maxDays: number };

export function CartPage() {
  const { cart, setQty, clear, user, ready, sessionUnavailable } = useStore();
  const router = useRouter();
  const userId = user?.id;
  const [paymentMethod, setPaymentMethod] = useState("COD");
  const [zone, setZone] = useState<CheckoutShipping["deliveryZone"]>("HCM");
  const [voucher, setVoucher] = useState("");
  const [promo, setPromo] = useState("");
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [submitError, setSubmitError] = useState("");
  const inFlight = useRef(false);
  const retryKey = useRef<{ cart: string; key: string; guestToken?: string } | undefined>(undefined);
  const shippingForm = useRef<HTMLFormElement>(null);
  const [shippingStatus, setShippingStatus] = useState<{ userId: number; text: string; error?: boolean }>();
  const [available, setAvailable] = useState<{ ids: string; items: Availability[]; error?: string }>();
  const [options, setOptions] = useState<{ userId?: number; sepay: boolean; codBlocked: boolean; vouchers: number[]; failed: boolean }>();
  const [quoteResult, setQuoteResult] = useState<{ input: string; quote?: Quote; error?: string }>();
  const ids = cart.map(line => line.productId).join(",");
  const availability = available?.ids === ids ? available : undefined;
  const selectedOptions = options?.userId === userId ? options : undefined;
  const items = useMemo(() => new Map(availability?.items.map(item => [item.id, item])), [availability]);
  const subtotal = cart.reduce((sum, line) => sum + (items.get(line.productId)?.price ?? 0) * line.quantity, 0);
  const invalidLines = cart.some(line => (items.get(line.productId)?.stock ?? 0) < line.quantity);
  const voucherId = selectedOptions?.vouchers.includes(Number(voucher)) ? Number(voucher) : null;
  const quoteInput = cart.length && cart.length <= 50 && !invalidLines
    ? JSON.stringify({ items: cart, paymentMethod, deliveryZone: zone, lateVoucherOrderId: voucherId, promoCode: promo.trim() || undefined })
    : "";
  const quoteInputKey = quoteInput && `${userId}:${revision}:${quoteInput}`;
  const currentQuote = quoteResult?.input === quoteInputKey ? quoteResult : undefined;

  useEffect(() => {
    if (!ids || ids.split(",").length > 50) return;
    const request = new AbortController();
    api<Availability[]>(`/products/availability?ids=${encodeURIComponent(ids)}`, { signal: request.signal })
      .then(result => setAvailable({ ids, items: result }))
      .catch(error => {
        if (!request.signal.aborted) setAvailable({ ids, items: [], error: message(error) });
      });
    return () => request.abort();
  }, [ids, revision]);

  useEffect(() => {
    const request = new AbortController();
    Promise.allSettled([
      api<PaymentOptions>("/payment-options", { signal: request.signal }),
      userId ? api<number[]>("/orders/late-vouchers", { signal: request.signal }) : Promise.resolve<number[]>([]),
    ]).then(([payments, vouchers]) => {
      if (request.signal.aborted) return;
      const codBlocked = payments.status === "fulfilled" && !!payments.value.codBlocked;
      if (payments.status === "fulfilled" && !payments.value.sepayEnabled) setPaymentMethod("COD");
      else if (codBlocked) setPaymentMethod("SEPAY");
      if (vouchers.status === "fulfilled") {
        setVoucher(value => vouchers.value.includes(Number(value)) ? value : "");
      }
      setOptions({
        userId,
        codBlocked,
        sepay: payments.status === "fulfilled" && payments.value.sepayEnabled,
        vouchers: vouchers.status === "fulfilled" ? vouchers.value : [],
        failed: payments.status === "rejected" || vouchers.status === "rejected",
      });
    });
    return () => request.abort();
  }, [userId, revision]);

  useEffect(() => {
    if (!quoteInputKey) return;
    const request = new AbortController();
    const timer = window.setTimeout(() => {
      api<Quote>("/orders/quote", { method: "POST", body: quoteInput, signal: request.signal })
        .then(quote => setQuoteResult({ input: quoteInputKey, quote }))
        .catch(error => {
          if (!request.signal.aborted) setQuoteResult({ input: quoteInputKey, error: message(error) });
        });
    }, 120);
    return () => { window.clearTimeout(timer); request.abort(); };
  }, [quoteInput, quoteInputKey]);

  function refresh() {
    setAvailable(undefined);
    setRevision(value => value + 1);
  }

  async function checkout(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!currentQuote?.quote || inFlight.current) return;
    const fields = Object.fromEntries(new FormData(event.currentTarget));
    inFlight.current = true;
    setBusy(true);
    setSubmitError("");
    const cartKey = `${userId ?? "guest"}:${JSON.stringify(cart)}`;
    const storageKey = "moc-checkout-request";
    try {
      let previous = retryKey.current;
      try { previous ??= JSON.parse(sessionStorage.getItem(storageKey) || "null") ?? undefined; } catch {}
      const matching = previous?.cart === cartKey ? previous : undefined;
      const requestKey = matching?.key ?? crypto.randomUUID();
      const guestToken = userId ? undefined : matching?.guestToken ?? crypto.randomUUID();
      retryKey.current = { cart: cartKey, key: requestKey, guestToken };
      try { sessionStorage.setItem(storageKey, JSON.stringify(retryKey.current)); } catch {}
      const order = await api<Order>(guestToken ? "/guest/orders" : "/orders", {
        ...json("POST", { ...fields, ...JSON.parse(quoteInput), requestKey, expectedTotal: currentQuote.quote.total }),
        headers: guestToken ? { "X-Guest-Checkout": guestToken } : undefined,
      });
      try { sessionStorage.removeItem(storageKey); } catch {}
      retryKey.current = undefined;
      clear();
      router.replace(guestToken ? `/guest-order/${order.id}?placed=1` : `/orders/${order.id}?placed=1`);
    } catch (error) {
      setSubmitError(message(error));
      refresh();
    } finally {
      setBusy(false);
      inFlight.current = false;
    }
  }

  async function savedShipping(save: boolean) {
    const form = shippingForm.current;
    if (!userId || !form || inFlight.current || (save && !form.reportValidity())) return;
    inFlight.current = true;
    setBusy(true);
    setShippingStatus(undefined);
    try {
      if (save) {
        const fields = Object.fromEntries(new FormData(form));
        await api("/checkout/shipping", json("PUT", { ...fields, deliveryZone: zone }));
        setShippingStatus({ userId, text: "Đã lưu thông tin giao hàng." });
      } else {
        const saved = await api<CheckoutShipping | undefined>("/checkout/shipping");
        if (!saved) {
          setShippingStatus({ userId, text: "Bạn chưa lưu thông tin giao hàng." });
        } else if (shippingForm.current === form) {
          (form.elements.namedItem("recipient") as HTMLInputElement).value = saved.recipient;
          (form.elements.namedItem("phone") as HTMLInputElement).value = saved.phone;
          (form.elements.namedItem("address") as HTMLTextAreaElement).value = saved.address;
          setZone(saved.deliveryZone);
        }
      }
    } catch (error) {
      setShippingStatus({ userId, text: message(error), error: true });
    } finally {
      setBusy(false);
      inFlight.current = false;
    }
  }

  return (
    <>
      <h1>Giỏ hàng của bạn</h1>
      {!ready && !sessionUnavailable && !cart.length ? <p role="status">Đang tải giỏ hàng…</p> : !cart.length ? (
        <p>Giỏ hàng còn trống. <Link className="textlink" href="/products">Khám phá sản phẩm ↗</Link></p>
      ) : (
        <div className="checkout-layout">
          <section aria-label="Sản phẩm trong giỏ">
            {availability?.error && <p role="alert">{availability.error} <button className="chip" onClick={refresh}>Thử lại</button></p>}
            {cart.length > 50 && <p role="alert">Mỗi đơn hỗ trợ tối đa 50 sản phẩm khác nhau.</p>}
            {cart.map(line => {
              const product = items.get(line.productId);
              const name = product?.name || `Sản phẩm #${line.productId}`;
              return (
                <div className="cartrow" key={line.productId}>
                  <h2>{name}</h2>
                  <p>{product ? money(product.price) : availability?.error ? "Chưa có giá" : availability ? "Không còn bán" : "Đang tải giá…"}</p>
                  <div className="cart-quantity">
                    <QuantityPicker value={line.quantity} name={name} disabled={busy}
                      max={Math.min(99, product?.stock ?? 0)} onChange={n => setQty(line.productId, n)} />
                    <button type="button" className="remove-line" disabled={busy}
                      onClick={() => setQty(line.productId, 0)} aria-label={`Xóa ${name}`}>Xóa</button>
                  </div>
                  {product && product.stock < line.quantity && <p className="error">Chỉ còn {product.stock} sản phẩm.</p>}
                </div>
              );
            })}
            {availability && !availability.error && <p className="total">Tạm tính <strong>{money(currentQuote?.quote?.subtotal ?? subtotal)}</strong></p>}
          </section>
          <section className="form-card" aria-label="Thanh toán">
            {!ready && !sessionUnavailable ? <p role="status">Đang tải thanh toán…</p> : (
              <form key={userId ?? "guest"} ref={shippingForm} onSubmit={checkout} className="form-stack">
                <h2>Thông tin giao nhận</h2>
                {userId ? (
                  <div><button type="button" className="chip" disabled={busy} onClick={() => void savedShipping(false)}>Dùng thông tin đã lưu</button></div>
                ) : (
                  <p><LoginLink className="textlink">Đăng nhập để lưu thông tin giao hàng</LoginLink></p>
                )}
                <label>Người nhận<input name="recipient" required maxLength={100} defaultValue={user?.name} autoComplete="name" readOnly={busy} /></label>
                <label>Số điện thoại<input name="phone" type="tel" required minLength={9} maxLength={20} autoComplete="tel" readOnly={busy} /></label>
                <label>Địa chỉ<textarea name="address" required minLength={10} maxLength={500} autoComplete="street-address" readOnly={busy} /></label>
                <label>Khu vực giao
                  <select value={zone} onChange={event => setZone(event.target.value === "HCM" ? "HCM" : "OTHER")} disabled={busy}>
                    <option value="HCM">TP. Hồ Chí Minh</option>
                    <option value="OTHER">Ngoài TP. Hồ Chí Minh</option>
                  </select>
                </label>
                {userId && <div><button type="button" className="chip" disabled={busy} onClick={() => void savedShipping(true)}>Lưu thông tin giao hàng</button></div>}
                {shippingStatus && shippingStatus.userId === userId && (
                  <p role={shippingStatus.error ? "alert" : "status"} className={shippingStatus.error ? "error" : undefined}>{shippingStatus.text}</p>
                )}
                <label>Phương thức thanh toán
                  <select value={paymentMethod} onChange={event => setPaymentMethod(event.target.value)} disabled={busy}>
                    <option value="COD" disabled={selectedOptions?.codBlocked}>Tiền mặt khi nhận hàng (COD)</option>
                    {selectedOptions?.sepay && <option value="SEPAY">Chuyển khoản ngân hàng qua SePay</option>}
                  </select>
                </label>
                {selectedOptions?.codBlocked && <p role="status" className="error">
                  COD tạm khóa do có từ 5 lỗi trong 30 ngày. {selectedOptions.sepay ? "Bạn có thể chuyển khoản qua SePay." : "Hiện chưa có phương thức thanh toán khả dụng."}
                  {" "}<a className="textlink" href="/faults">Xem lỗi và khiếu nại</a>
                </p>}
                <label>Mã giảm giá
                  <input value={promo} maxLength={32} disabled={busy || !!voucherId}
                    onChange={event => setPromo(event.target.value.toUpperCase())} placeholder="Nhập mã để kiểm tra" />
                  {promo && <button type="button" className="chip" disabled={busy} onClick={() => setPromo("")}>Bỏ mã</button>}
                </label>
                {selectedOptions?.vouchers.length ? (
                  <label>Voucher giao trễ
                    <select value={voucher} onChange={event => setVoucher(event.target.value)} disabled={busy || !!promo.trim()}>
                      <option value="">Chọn voucher</option>
                      {selectedOptions.vouchers.map(id => <option key={id} value={id}>Giảm 15.000 ₫ · Đơn #{id}</option>)}
                    </select>
                    <small>Áp dụng cho đơn từ 50.000 ₫.</small>
                  </label>
                ) : null}
                {selectedOptions?.failed && <p role="status">Chưa tải đủ phương thức thanh toán hoặc voucher. <button type="button" className="chip" onClick={refresh}>Thử lại</button></p>}
                {currentQuote?.quote && (
                  <div aria-live="polite">
                    <p>Dự kiến giao sau {currentQuote.quote.minDays}–{currentQuote.quote.maxDays} ngày kể từ {paymentMethod === "COD" ? "lúc đặt hàng" : "khi xác nhận thanh toán"}.</p>
                    <p>Phí giao hàng {money(0)}{currentQuote.quote.discount > 0 && ` · Giảm ${money(currentQuote.quote.discount)}`}</p>
                    <p className="total">Tổng thanh toán <strong>{money(currentQuote.quote.total)}</strong></p>
                  </div>
                )}
                {quoteInput && !currentQuote && <p role="status">Đang kiểm tra tồn kho và tổng tiền…</p>}
                {currentQuote?.error && <p className="error" role="alert">{currentQuote.error} <button type="button" className="chip" onClick={refresh}>Thử lại</button></p>}
                {submitError && <p className="error" role="alert">{submitError}</p>}
                <button className="primary" disabled={busy || !currentQuote?.quote}>
                  {busy ? "Đang xử lý…" : "Xác nhận đặt hàng"}
                </button>
              </form>
            )}
          </section>
        </div>
      )}
    </>
  );
}
