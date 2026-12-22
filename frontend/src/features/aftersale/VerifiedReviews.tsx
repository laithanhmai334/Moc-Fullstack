"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { ProductRating } from "@/components/catalog/ProductRating";
import { api, message } from "@/lib/api";
import type { ProductReviewSummary, VerifiedProductReview } from "@/types";
import { ProductReviewForm } from "./ProductReviewForm";
import type { DemoReview } from "./demoReviews";

const pageSize = 25;
const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "medium",
  timeZone: "Asia/Ho_Chi_Minh",
});

function ReviewEntry({
  rating,
  content,
  createdAt,
  reviewer_name,
}: Pick<VerifiedProductReview, "rating" | "content" | "reviewer_name"> & { createdAt?: string }) {
  return (
    <article className="verified-review">
      <strong className="verified-review-name">{reviewer_name?.trim() || "Người mua"}</strong>
      <header>
        <span
          className="verified-review-stars"
          role="img"
          aria-label={`${rating} trên 5 sao`}
        >
          {"★".repeat(rating)}
          {"☆".repeat(5 - rating)}
        </span>
        {createdAt ? (
          <>
            <span className="verified-review-purchase">Đã mua hàng</span>
            <time dateTime={createdAt}>
              {dateFormat.format(new Date(createdAt))}
            </time>
          </>
        ) : (
          <small className="muted">Đánh giá mẫu</small>
        )}
      </header>
      <p>{content}</p>
    </article>
  );
}

export function VerifiedReviews({
  productId,
  summary,
  demoReviews,
}: {
  productId: number;
  summary?: ProductReviewSummary | null;
  demoReviews?: readonly DemoReview[];
}) {
  const router = useRouter();
  const [page, setPage] = useState(0);
  const [result, setResult] = useState<{
    page: number;
    items: VerifiedProductReview[];
  }>();
  const [error, setError] = useState("");
  const [attempt, retry] = useState(0);

  useEffect(() => {
    if (summary?.count === 0) return;
    const controller = new AbortController();
    api<VerifiedProductReview[]>(
      `/products/${productId}/verified-reviews?page=${page}`,
      { signal: controller.signal },
    )
      .then((items) => {
        if (!controller.signal.aborted) setResult({ page, items });
      })
      .catch((reason) => {
        if (!controller.signal.aborted) setError(message(reason));
      });
    return () => controller.abort();
  }, [productId, page, attempt, summary?.count]);

  function changePage(next: number) {
    setError("");
    setPage(next);
  }

  const items = result?.page === page ? result.items : undefined;
  const empty = summary?.count === 0 || items?.length === 0;
  const showDemo =
    !error && empty && page === 0 && !items?.length && demoReviews?.length;
  const hasMore = Boolean(
    items?.length &&
      (summary
        ? (page + 1) * pageSize < summary.count
        : items.length === pageSize),
  );

  return (
    <section
      id="danh-gia"
      className="admin-product-section verified-reviews"
      aria-labelledby="verified-reviews-title"
    >
      <h2 id="verified-reviews-title">Đánh giá từ người mua</h2>
      {!!summary?.count && <ProductRating summary={summary} />}
      <ProductReviewForm
        productId={productId}
        onPublished={() => {
          changePage(0);
          retry((value) => value + 1);
          router.refresh();
        }}
      />
      {error && (
        <p role="alert" className="error">
          {error}{" "}
          <button
            type="button"
            className="chip"
            onClick={() => {
              setError("");
              retry((value) => value + 1);
            }}
          >
            Thử lại
          </button>
        </p>
      )}
      {!error && empty && (
        <p className="muted">
          {page === 0
            ? "Chưa có đánh giá từ người mua đã xác minh."
            : "Trang này không còn đánh giá."}
        </p>
      )}
      {!!showDemo && (
        <section aria-labelledby="demo-reviews-title">
          <h3 id="demo-reviews-title">Đánh giá minh họa</h3>
          <div className="verified-review-grid">
            {demoReviews.map((item) => (
              <ReviewEntry key={item.content} {...item} />
            ))}
          </div>
        </section>
      )}
      {!error && !empty && !items && <p role="status">Đang tải đánh giá…</p>}
      {!!items?.length && (
        <div className="verified-review-grid">
          {items.map(({ created_at, ...item }, index) => (
            <ReviewEntry key={`${created_at}-${index}`} {...item} createdAt={created_at} />
          ))}
        </div>
      )}
      {(page > 0 || hasMore) && (
        <nav className="verified-review-pages" aria-label="Phân trang đánh giá">
          <button
            type="button"
            className="chip"
            disabled={page === 0}
            onClick={() => changePage(page - 1)}
          >
            Trang trước
          </button>
          <span>Trang {page + 1}</span>
          <button
            type="button"
            className="chip"
            disabled={!hasMore}
            onClick={() => changePage(page + 1)}
          >
            Trang sau
          </button>
        </nav>
      )}
    </section>
  );
}
