"use client";

import type { ReactNode } from "react";
import { OrderItemImage } from "@/features/orders/OrderItems";
import { useLocalTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { money } from "@/lib/api";
import type { ExchangeLine, ExchangeProductImage } from "@/types";

type ExchangeItemRow = {
  key: string;
  returnedName: string;
  returnedQuantity?: number;
  replacementNames: string[];
  returned: ReactNode;
  replacements: ReactNode;
};
const itemFields: FilterField<ExchangeItemRow>[] = [
  ["Hàng trả", "text", row => row.returnedName],
  ["Số lượng hàng trả", "number", row => row.returnedQuantity],
  ["Hàng thay thế", "text", row => row.replacementNames],
];

function ExchangeItemsTable({ rows }: { rows: ExchangeItemRow[] }) {
  const table = useLocalTableFilter("sản phẩm trong yêu cầu đổi hàng", itemFields, rows);
  return <>
    {table.control}
    <DashboardTable label="Sản phẩm trong yêu cầu đổi hàng" columns={["Hàng trả", "Hàng thay thế"]}>
      {table.rows?.map(row => <tr key={row.key}><th scope="row">{row.returned}</th><td>{row.replacements}</td></tr>)}
    </DashboardTable>
  </>;
}

function ExchangeProduct({ label, name, quantity, price, image }: {
  label: string;
  name: string;
  quantity: number;
  price?: number | null;
  image?: ExchangeProductImage | null;
}) {
  return (
    <div className="exchange-summary-product">
      <OrderItemImage item={image ?? {}} />
      <div>
        <small>{label}</small>
        <strong>{name} × {quantity}</strong>
        {price != null && <small>{money(price)}</small>}
      </div>
    </div>
  );
}

export function ExchangeItems({ lines, table = false }: { lines: ExchangeLine[]; table?: boolean }) {
  const combined = lines.find(line => line.replacementQuantity === 1);
  const rows = lines.map<ExchangeItemRow>(line => ({
    key: `${line.sourceExchangeId ?? "order"}:${line.productId}`,
    returnedName: line.productName,
    returnedQuantity: line.quantity,
    replacementNames: [
      ...(line.replacementQuantity == null ? [line.replacementProductName ?? line.productName] : []),
      ...(line.secondReplacementProductName ? [line.secondReplacementProductName] : []),
    ],
    returned: <ExchangeProduct label="Sản phẩm trả lại" name={line.productName}
      quantity={line.quantity} image={line.originalImage} />,
    replacements: <>
      {line.replacementQuantity == null && <ExchangeProduct label="Sản phẩm thay thế" name={line.replacementProductName ?? line.productName}
        quantity={line.quantity} price={line.replacementUnitPrice}
        image={line.replacementImage ?? (line.replacementProductId == null ? line.originalImage : undefined)} />}
      {line.secondReplacementProductName && (
        <ExchangeProduct label="Sản phẩm thay thế thứ hai" name={line.secondReplacementProductName}
          quantity={line.quantity} price={line.secondReplacementUnitPrice} image={line.secondReplacementImage} />
      )}
    </>,
  }));
  const combinedProduct = combined?.replacementProductName && (
    <ExchangeProduct label="Sản phẩm thay thế khi đổi gộp" name={combined.replacementProductName}
      quantity={1} price={combined.replacementUnitPrice} image={combined.replacementImage} />
  );
  if (table) {
    if (combinedProduct && combined?.replacementProductName) {
      rows.push({
        key: "combined", returnedName: "Đổi gộp", replacementNames: [combined.replacementProductName],
        returned: "Đổi gộp", replacements: combinedProduct,
      });
    }
    return <ExchangeItemsTable rows={rows} />;
  }
  return (
    <ul className="exchange-summary-items" aria-label="Sản phẩm trong yêu cầu đổi hàng">
      {rows.map(row => <li key={row.key}>{row.returned}{row.replacements}</li>)}
      {combinedProduct && <li>{combinedProduct}</li>}
    </ul>
  );
}
