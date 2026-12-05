"use client";

import { useState } from "react";
import { productImages } from "@/components/catalog/productImages";
import { money } from "@/lib/api";
import type { Order } from "@/types";
import "./order-items.css";

type Item = Order["items"][number];
const PREVIEW_LIMIT = 3;

export function OrderItemImage({ item }: { item: Pick<Item, "sku" | "imageUrl"> }) {
  const [failed, setFailed] = useState<string[]>([]);
  const source = [item.imageUrl, item.sku ? productImages[item.sku] : undefined]
    .find((url): url is string => !!url && !failed.includes(url));

  return (
    <span className="order-item-image" aria-hidden="true">
      {source ? (
        <img src={source} alt="" width={56} height={56} loading="lazy" decoding="async"
          onError={() => setFailed(current => [...current, source])} />
      ) : <span>Chưa có ảnh</span>}
    </span>
  );
}

export function OrderItems({ items, preview = false, showPrices = !preview }: {
  items: Item[];
  preview?: boolean;
  showPrices?: boolean;
}) {
  const visibleItems = preview ? items.slice(0, PREVIEW_LIMIT) : items;
  const remaining = items.length - visibleItems.length;

  return (
    <ul className="order-items" aria-label="Sản phẩm trong đơn">
      {visibleItems.map(item => (
        <li className="order-item" key={item.productId}>
          <OrderItemImage item={item} />
          <div className="order-item-info">
            <strong>{item.productName}</strong>
            <small>Số lượng {item.quantity}</small>
          </div>
          {showPrices && <span className="order-item-price">{money(item.unitPrice * item.quantity)}</span>}
        </li>
      ))}
      {remaining > 0 && <li className="order-items-more">Và {remaining} sản phẩm khác</li>}
    </ul>
  );
}
