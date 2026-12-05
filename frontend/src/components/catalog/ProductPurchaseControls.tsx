"use client";

import { useStore } from "@/providers/StoreProvider";

export function ProductPurchaseControls({ id, stock }: { id: number; stock: number }) {
  const { add } = useStore();
  return (
    <button type="button" className="primary" disabled={stock <= 0} onClick={() => add(id)}>
      {stock > 0 ? "Thêm vào giỏ hàng" : "Hết hàng"}
    </button>
  );
}
