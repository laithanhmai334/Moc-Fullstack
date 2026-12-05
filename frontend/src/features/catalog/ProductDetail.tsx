"use client";
import { useEffect, useState } from "react";
import { api, message, money } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import { Bottle } from "@/components/catalog/Bottle";
import type { Product } from "@/types";
import { ProductImage } from "@/components/catalog/ProductImage";
import { ProductDescription } from "@/components/catalog/ProductDescription";
export function ProductDetail({ id }: { id: string }) {
  const [product, setProduct] = useState<Product | null>(null),
    [error, setError] = useState("");
  const { add } = useStore();
  useEffect(() => {
    api<Product>("/products/" + id)
      .then(setProduct)
      .catch((e) => setError(message(e)));
  }, [id]);
  if (error) return <p className="error">{error}</p>;
  if (!product) return <p>Đang tải…</p>;
  return (
    <div className="product-detail">
  <ProductImage product={product} large />
      <div>
        <span className="eyebrow">{product.category}</span>
        <h1>{product.name}</h1>
        <h2>{money(product.price)}</h2>
        <ProductDescription value={product.description} format={product.descriptionFormat} />
        <p>Loại da: {product.skins}</p>
        {product.needs && <p>Nhu cầu: {product.needs}</p>}
        <p>Thành phần khai báo: {product.ingredients}</p>
        <p>Tồn kho: {product.stock}</p>
        <button
          className="primary"
          disabled={!product.stock}
          onClick={() => add(product.id)}
        >
          Thêm vào giỏ hàng +
        </button>
        <p className="muted">
          Thuộc tính minh họa cho dự án học tập. Đối chiếu nhãn và nguồn nhà
          cung cấp trước khi dùng thực tế.
        </p>
      </div>
    </div>
  );
}
