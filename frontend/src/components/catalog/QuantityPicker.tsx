"use client";

import { useState } from "react";

export function QuantityPicker({ value, max, name = "", disabled, onChange }: {
  value: number; max: number; name?: string; disabled?: boolean; onChange: (qty: number) => void;
}) {
  const [draft, setDraft] = useState<string>();
  const label = name ? " " + name : "";
  const commit = (n: number) => {
    setDraft(undefined);
    if (Number.isInteger(n) && max > 0) onChange(Math.max(1, Math.min(max, n)));
  };
  return <div className="quantity-picker" role="group" aria-label={"Chọn số lượng" + label}>
    <button type="button" aria-label={"Giảm số lượng" + label} disabled={disabled || value <= 1}
      onClick={() => commit(value - 1)}>−</button>
    <input className="moc-quantity" aria-label={"Số lượng" + label} type="number" inputMode="numeric"
      min={1} max={max} disabled={disabled || !max} value={draft ?? value}
      onChange={e => setDraft(e.target.value)}
      onBlur={e => commit(e.currentTarget.valueAsNumber)}
      onKeyDown={e => { if (e.key === "Enter") { e.preventDefault(); e.currentTarget.blur(); } }} />
    <button type="button" aria-label={"Tăng số lượng" + label} disabled={disabled || value >= max}
      onClick={() => commit(value + 1)}>+</button>
  </div>;
}
