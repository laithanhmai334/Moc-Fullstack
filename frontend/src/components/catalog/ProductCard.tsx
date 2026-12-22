"use client";
import Link from "next/link";
import { useStore } from "@/providers/StoreProvider";
import type { CatalogCard } from "@/types";
import { ProductImage } from "@/components/catalog/ProductImage";
import { ProductDescription } from "@/components/catalog/ProductDescription";
import { ProductRating } from "./ProductRating";
import { CatalogPrice } from "./CatalogPrice";
export function ProductCard({
  product: p,
  catalogHref,
}: {
  product: CatalogCard;
  catalogHref?: string;
}) {
  const { add } = useStore();
  const href =
    catalogHref && catalogHref !== "/products"
      ? { pathname: `/products/${p.id}`, query: { from: catalogHref } }
      : `/products/${p.id}`;
  return (
    <article className="product">
      <div className={`visual tone-${p.bottle}`}>
        <Link href={href} prefetch={false} aria-label={`Xem ${p.name}`}>
          <ProductImage product={p} hoverPreview />
        </Link>
        <button
          className="add"
          aria-label={`Thêm ${p.name} vào giỏ`}
          disabled={!p.stock}
          onClick={() => add(p.id)}
        >
          +
        </button>
      </div>
      <div className="category">{p.category}</div>
      <h3>
        <Link href={href} prefetch={false}>
          {p.name}
        </Link>
      </h3>
      {!!p.reviewSummary?.count && p.reviewSummary.average != null && (
        <ProductRating summary={p.reviewSummary} />
      )}
      <ProductDescription
        value={p.description}
        format={p.descriptionFormat}
        summary
      />
      <span className="price"><CatalogPrice {...p} /></span>
      <small className="stock">{p.stock ? "Còn hàng" : "Hết hàng"}</small>
    </article>
  );
}
