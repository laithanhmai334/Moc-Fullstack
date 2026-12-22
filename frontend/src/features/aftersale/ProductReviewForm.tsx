"use client";

import { useEffect, useId, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { AfterSaleState, ProductReviewEligibility } from "@/types";
import "./after-sale.css";

type Props = { productId: number; onPublished: () => void };

export function ProductReviewForm(props: Props) {
  const { user } = useStore();
  return user ? <EligibleProductReviewForm key={user.id} {...props} /> : null;
}

function EligibleProductReviewForm({ productId, onPublished }: Props) {
  const moderationNote = useId();
  const [orderId, setOrderId] = useState<number | null>(null);
  const [revision, setRevision] = useState(0);
  const [eligibilityError, setEligibilityError] = useState("");
  const [submitError, setSubmitError] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [content, setContent] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const request = new AbortController();
    api<ProductReviewEligibility>(`/products/${productId}/review-eligibility`, {
      signal: request.signal,
    })
      .then((result) => {
        if (!request.signal.aborted) setOrderId(result.orderId ?? null);
      })
      .catch((error) => {
        if (!request.signal.aborted) setEligibilityError(message(error));
      });
    return () => request.abort();
  }, [productId, revision]);

  function checkEligibility() {
    setEligibilityError("");
    setRevision((value) => value + 1);
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (orderId === null || busy || !content.trim()) return;
    const rating = Number(new FormData(event.currentTarget).get("rating"));
    setBusy(true);
    setSubmitError("");
    setConfirmation("");
    try {
      const state = await api<AfterSaleState>(
        `/orders/${orderId}/reviews`,
        json("POST", { productId, rating, content }),
      );
      const visible = state.reviews.find(
        (review) => review.product_id === productId,
      )?.visible;
      setConfirmation(
        visible === false
          ? "Đã gửi đánh giá. Đánh giá đang chờ kiểm duyệt."
          : "Đã gửi đánh giá. Cảm ơn bạn đã chia sẻ!",
      );
      setOrderId(null);
      setContent("");
      checkEligibility();
      if (visible !== false) onPublished();
    } catch (error) {
      setSubmitError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div role="status">{confirmation && <p>{confirmation}</p>}</div>
      {eligibilityError && (
        <p className="error" role="alert">
          Không kiểm tra được quyền đánh giá. {eligibilityError}{" "}
          <button type="button" className="chip" onClick={checkEligibility}>
            Thử lại
          </button>
        </p>
      )}
      {orderId !== null && (
        <div className="after-sale product-review-form">
          <h3>Đánh giá sản phẩm</h3>
          <p className="muted">Đơn hàng #{orderId}</p>
          <form onSubmit={submit}>
            <label>
              Số sao
              <select name="rating" defaultValue="5" disabled={busy}>
                {[5, 4, 3, 2, 1].map((value) => (
                  <option key={value} value={value}>
                    {value} sao
                  </option>
                ))}
              </select>
            </label>
            <label>
              Đánh giá
              <textarea
                value={content}
                onChange={(event) => setContent(event.target.value)}
                maxLength={2000}
                required
                disabled={busy}
                aria-describedby={moderationNote}
              />
            </label>
            <p id={moderationNote} className="muted">
              Nội dung có thể được kiểm tra bằng Google Gemini trước khi công
              khai. Đánh giá công khai có thể hiển thị phần tên cuối trong tên
              tài khoản. Tránh ghi thông tin cá nhân.
            </p>
            {submitError && (
              <p className="error" role="alert">
                {submitError}
              </p>
            )}
            <div>
              <button type="submit" disabled={busy || !content.trim()}>
                {busy ? "Đang gửi…" : "Gửi đánh giá"}
              </button>
            </div>
          </form>
        </div>
      )}
    </>
  );
}
