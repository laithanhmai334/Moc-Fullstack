import { OrderItemImage } from "@/features/orders/OrderItems";
import { money } from "@/lib/api";
import type { ExchangeLine, ExchangeProductImage } from "@/types";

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

export function ExchangeItems({ lines }: { lines: ExchangeLine[] }) {
  return (
    <ul className="exchange-summary-items" aria-label="Sản phẩm trong yêu cầu đổi hàng">
      {lines.map(line => (
        <li key={`${line.sourceExchangeId ?? "order"}:${line.productId}`}>
          <ExchangeProduct label="Sản phẩm trả lại" name={line.productName}
            quantity={line.quantity} image={line.originalImage} />
          <ExchangeProduct label="Sản phẩm thay thế" name={line.replacementProductName ?? line.productName}
            quantity={line.quantity} price={line.replacementUnitPrice}
            image={line.replacementImage ?? (line.replacementProductId == null ? line.originalImage : undefined)} />
          {line.secondReplacementProductName && (
            <ExchangeProduct label="Sản phẩm thay thế thứ hai" name={line.secondReplacementProductName}
              quantity={line.quantity} price={line.secondReplacementUnitPrice} image={line.secondReplacementImage} />
          )}
        </li>
      ))}
    </ul>
  );
}
