"use client";

import { useEffect, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";
import type { AfterSaleState } from "@/types";
import { ExchangePanel } from "./ExchangePanel";
import "./after-sale.css";

export function AfterSalePanel({ orderId }: { orderId: number }) {
  const path = "/orders/" + orderId;
  const [data, setData] = useState<AfterSaleState>();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  const [product, setProduct] = useState("");
  const [rating, setRating] = useState("5");
  const [content, setContent] = useState("");

  useEffect(() => {
    const request = new AbortController();
    void api<AfterSaleState>(path + "/after-sale", { signal: request.signal }).then(value => {
      if (!request.signal.aborted) { setData(value); setError(""); }
    }).catch(error => { if (!request.signal.aborted) setError(message(error)); });
    return () => request.abort();
  }, [path, revision]);

  async function submitReview(payload: { productId: number; rating: number; content: string }) {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      setData(await api<AfterSaleState>(path + "/reviews", json("POST", payload)));
      setProduct("");
      setContent("");
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  function review(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (selectedProduct) void submitReview({ productId: selectedProduct.productId, rating: Number(rating), content });
  }

  const products = data?.reviewProducts ?? Array.from(new Map(data?.order.items.map(item => [item.productId, item])).values());
  const pending = products.filter(item => !data?.reviews.some(review => review.product_id === item.productId));
  const selectedProduct = pending.find(item => String(item.productId) === product);
  return (
    <section id="order-after-sale" className="after-sale" aria-label="Đổi trả hàng và đánh giá">
      {error && <p className="error" role="alert">{error} <button type="button" onClick={() => setRevision(value => value + 1)}>Tải lại</button></p>}
      {!data && !error && <p role="status">Đang tải thông tin đổi trả và đánh giá…</p>}
      {data?.order.status === "DELIVERED" && (
        <>
          <ExchangePanel orderId={orderId} onRefresh={() => setRevision(value => value + 1)} />
          {pending.length > 0 && !selectedProduct && <button type="button" onClick={() => {
            if (product) {
              setContent("");
              setRating("5");
            }
            setProduct(String(pending[0].productId));
          }}>Đánh giá sản phẩm</button>}
          {selectedProduct && (
            <form onSubmit={review}>
              <label>Sản phẩm<select value={product} onChange={event => setProduct(event.target.value)} disabled={busy}>
                {pending.map(item => <option key={item.productId} value={item.productId}>{item.productName}</option>)}
              </select></label>
              <label>Số sao<select value={rating} onChange={event => setRating(event.target.value)} disabled={busy}>
                {[5, 4, 3, 2, 1].map(value => <option key={value} value={value}>{value} sao</option>)}
              </select></label>
              <label>Đánh giá<textarea value={content} onChange={event => setContent(event.target.value)} maxLength={2000} required disabled={busy} aria-describedby="review-moderation-note" /></label>
              <p id="review-moderation-note" className="muted">
                Nội dung có thể được kiểm tra bằng Google Gemini trước khi công khai.
                Đánh giá công khai có thể hiển thị phần tên cuối trong tên tài khoản.
                Tránh ghi thông tin cá nhân.
              </p>
              <div className="after-sale-actions">
                <button disabled={busy || !content.trim()}>{busy ? "Đang gửi…" : "Gửi đánh giá"}</button>
                <button type="button" disabled={busy} onClick={() => setProduct("")}>Đóng</button>
              </div>
            </form>
          )}
          {data.reviews.map(review => <p key={review.product_id}>
            Đã đánh giá {products.find(item => item.productId === review.product_id)?.productName
              ?? data.order.items.find(item => item.productId === review.product_id)?.productName
              ?? `sản phẩm #${review.product_id}`} · {review.rating}/5 sao · {review.content}
            {review.visible === false && <small> · Chưa công khai</small>}
          </p>)}
        </>
      )}
    </section>
  );
}
