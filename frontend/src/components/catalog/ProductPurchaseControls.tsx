"use client";

import { useState } from "react";
import { QuantityPicker } from "./QuantityPicker";
import { useStore } from "@/providers/StoreProvider";

export function ProductPurchaseControls({ id, stock }: { id: number; stock: number }) {
  const { add, cart } = useStore();
  const [value, setValue] = useState(1);
  const remaining = Math.min(stock, 99) - (cart.find(line => line.productId === id)?.quantity ?? 0);
  const quantity = Math.min(value, remaining);
  return <div className="purchase-controls">
    {remaining > 0 ? <div className="purchase-quantity">
      <strong>Số lượng</strong>
      <QuantityPicker value={quantity} max={remaining} onChange={setValue} />
      <small>Có thể thêm {remaining}</small>
    </div> : stock > 0 && <p>Giỏ hàng đã đủ số lượng có thể mua.</p>}
    <button type="button" className="primary" disabled={remaining <= 0}
      onClick={() => { add(id, quantity); setValue(1); }}>
      {stock > 0 ? "Thêm vào giỏ hàng" : "Hết hàng"}
    </button>
  </div>;
}
