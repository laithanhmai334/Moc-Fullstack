"use client";

import { useState } from "react";
import { OrderItemImage } from "@/features/orders/OrderItems";
import type { Product } from "@/types";

type Choice = Pick<Product, "id" | "sku" | "name" | "imageUrl"> & { stock?: number; hidden?: boolean };

function normalize(text: string) {
  return text.toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "").replaceAll("đ", "d");
}

export function ProductPicker({ products, value, disabled, index, onChange }: {
  products: Choice[]; value: string; disabled: boolean; index?: number; onChange: (id: string) => void;
}) {
  const [search, setSearch] = useState("");
  const [editing, setEditing] = useState(false);
  const selected = products.find(p => String(p.id) === value);
  const query = normalize(search.trim());
  const matches = query ? products.filter(p => normalize(p.sku + " " + p.name).includes(query)) : products;

  function productInfo(product: Choice) {
    return <>
      <OrderItemImage item={product} />
      <span><strong>{product.name}</strong><small>SKU {product.sku}{product.hidden ? " · Đang ẩn" : " · Tồn kho " + product.stock}</small></span>
    </>;
  }

  if (selected && !editing) return (
    <button type="button" className="stock-product" disabled={disabled} onClick={() => setEditing(true)}>
      {productInfo(selected)}
      <span className="textlink">Đổi</span>
    </button>
  );

  return <div className="stock-picker">
    <label>Tìm sản phẩm {index}
      <input type="search" placeholder="Tên hoặc SKU" disabled={disabled} value={search}
        onChange={event => { setSearch(event.target.value); onChange(""); }}
        onKeyDown={event => { if (event.key === "Enter") event.preventDefault(); }} />
    </label>
    <div className="stock-options" role="group" aria-label={index ? "Sản phẩm " + index : "Sản phẩm"}>
      {matches.map(product => (
        <button type="button" key={product.id} className="stock-product" disabled={disabled}
          aria-pressed={product === selected}
          onClick={() => { onChange(String(product.id)); setSearch(""); setEditing(false); }}>
          {productInfo(product)}
          <span>{product === selected ? "Đã chọn" : "Chọn"}</span>
        </button>
      ))}
      {!matches.length && <small role="status">Không tìm thấy sản phẩm phù hợp.</small>}
    </div>
  </div>;
}
