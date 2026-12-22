"use client";

import { useState } from "react";
import { productImages } from "@/components/catalog/productImages";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { money } from "@/lib/api";
import type { Order } from "@/types";
import "./order-items.css";

import { useLocalTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";

type Item = Order["items"][number];
const PREVIEW_LIMIT = 3;
const itemFields: FilterField<Item>[] = [
  ["Sản phẩm", "text", row => row.productName],
  ["SKU", "text", row => row.sku],
  ["Số lượng", "number", row => row.quantity],
  ["Đơn giá", "number", row => row.unitPrice],
  ["Thành tiền", "number", row => row.unitPrice * row.quantity],
];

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

export function OrderItems({ items, preview = false, showPrices = !preview, table = false }: {
  items: Item[];
  preview?: boolean;
  showPrices?: boolean;
  table?: boolean;
}) {
  const visibleItems = preview ? items.slice(0, PREVIEW_LIMIT) : items;
  const remaining = items.length - visibleItems.length;

  if (table) return <OrderItemTable items={items} />;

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

function OrderItemTable({ items }: { items: Item[] }) {
  const advanced = useLocalTableFilter("sản phẩm trong đơn", itemFields, items);
  return <>
    {advanced.control}
    <DashboardTable label="Sản phẩm trong đơn" columns={["Sản phẩm", "Số lượng", "Đơn giá", "Thành tiền"]} wide>
      {advanced.rows?.map(item => <tr key={item.productId}>
        <th scope="row"><div className="order-item"><OrderItemImage item={item} /><span>{item.productName}</span></div></th>
        <td className="dashboard-number">{item.quantity}</td>
        <td className="dashboard-number">{money(item.unitPrice)}</td>
        <td className="dashboard-number">{money(item.unitPrice * item.quantity)}</td>
      </tr>)}
    </DashboardTable>
  </>;
}
