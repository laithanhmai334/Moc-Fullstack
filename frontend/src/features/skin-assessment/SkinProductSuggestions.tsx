"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { ProductCard } from "@/components/catalog/ProductCard";
import { api } from "@/lib/api";
import type { CatalogCard, ProductPage, SkinType } from "@/types";
import { skinLabels } from "./assessment";
import styles from "./skin-assessment.module.css";

type Suggestions =
  | { status: "loading" | "error" }
  | { status: "ready"; products: CatalogCard[] };

export function SkinProductSuggestions({ skin }: { skin: SkinType }) {
  const [suggestions, setSuggestions] = useState<Suggestions>({
    status: "loading",
  });
  const [attempt, setAttempt] = useState(0);
  const label = skinLabels[skin];
  const catalogHref = `/products?${new URLSearchParams({ skin: label })}`;
  const products = suggestions.status === "ready" ? suggestions.products : [];

  useEffect(() => {
    const controller = new AbortController();
    const query = new URLSearchParams({
      skin: label,
      cards: "true",
      size: "3",
    });

    api<ProductPage<CatalogCard>>(`/products?${query}`, {
      signal: AbortSignal.any([controller.signal, AbortSignal.timeout(6000)]),
    }).then(
      ({ items }) => {
        if (!controller.signal.aborted) {
          setSuggestions({ status: "ready", products: items });
        }
      },
      () => {
        if (!controller.signal.aborted) setSuggestions({ status: "error" });
      },
    );

    return () => controller.abort();
  }, [label, attempt]);

  return (
    <section
      className={styles.suggestions}
      aria-labelledby="skin-suggestions-heading"
    >
      <h2 id="skin-suggestions-heading">
        Gợi ý sản phẩm cho {label.toLocaleLowerCase("vi")}
      </h2>
      {suggestions.status === "loading" && (
        <p role="status">Đang tải sản phẩm…</p>
      )}
      {suggestions.status === "error" && (
        <>
          <p role="status">Chưa tải được sản phẩm gợi ý.</p>
          <button
            type="button"
            className="chip"
            onClick={() => {
              setSuggestions({ status: "loading" });
              setAttempt((current) => current + 1);
            }}
          >
            Thử lại
          </button>
        </>
      )}
      {products.length > 0 && (
        <div className={styles.suggestionGrid}>
          {products.map((product) => (
            <ProductCard
              key={product.id}
              product={product}
              catalogHref={catalogHref}
            />
          ))}
        </div>
      )}
      {suggestions.status === "ready" && products.length === 0 && (
        <p role="status">Danh mục hiện chưa có sản phẩm cho loại da này.</p>
      )}
      {suggestions.status !== "loading" && (
        <Link
          className={styles.catalogLink}
          href={products.length ? catalogHref : "/products"}
        >
          {products.length
            ? "Xem thêm sản phẩm theo loại da"
            : "Khám phá danh mục sản phẩm"}
        </Link>
      )}
    </section>
  );
}
