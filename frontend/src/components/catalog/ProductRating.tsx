import type { ProductReviewSummary } from "@/types";

export function ProductRating({
  summary,
}: {
  summary?: ProductReviewSummary | null;
}) {
  if (!summary) return null;
  if (!summary.count || summary.average == null)
    return <span className="product-rating-empty">Chưa có đánh giá</span>;
  const score = summary.average.toLocaleString("vi-VN", {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  });
  return (
    <span className="product-rating">
      <span aria-hidden="true">★</span>
      <strong>{score}/5</strong>
      <span>({summary.count.toLocaleString("vi-VN")} đánh giá)</span>
    </span>
  );
}
