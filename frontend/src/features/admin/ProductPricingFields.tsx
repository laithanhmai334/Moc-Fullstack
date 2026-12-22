"use client";

import { useState } from "react";
import { money } from "@/lib/api";

const localTime = new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short", timeStyle: "short", hourCycle: "h23",
});

export function ProductPricingFields({ startsAt, endsAt, list, cost, discount = 0, disabled, draft = false }: {
  startsAt?: string | null;
  endsAt?: string | null;
  list?: number | string;
  cost?: number | string;
  discount?: number | string;
  disabled: boolean;
  draft?: boolean;
}) {
  const [listValue, setListValue] = useState(String(list ?? ""));
  const [discountValue, setDiscountValue] = useState(String(discount));
  const listPrice = Number(listValue);
  const percent = Number(discountValue);
  const valid = Number.isInteger(listPrice) && listPrice >= 1 && listPrice <= 100000000
    && Number.isInteger(percent) && percent >= 0 && percent <= 99;
  const salePrice = Math.max(1, Math.floor((listPrice * (100 - percent) + 50) / 100));

  return (
    <>
      <label>Giá nhập (₫)
        <input name={draft ? "cost_price_vnd" : "costPrice"} type="number" min={0} max={100000000}
          defaultValue={cost} required={!draft} disabled={disabled} />
      </label>
      <label>Giá niêm yết (₫)
        <input name={draft ? "list_price_vnd" : "listPrice"} type="number" min={1} max={100000000}
          value={listValue} onChange={event => setListValue(event.target.value)} required={!draft} disabled={disabled} />
      </label>
      <label>Giảm giá (%)
        <input name={draft ? "discount_percent" : "discountPercent"} type="number" min={0} max={99}
          value={discountValue} onChange={event => setDiscountValue(event.target.value)} disabled={disabled} />
      </label>
      {!draft && percent > 0 && <>
        <label>Bắt đầu giảm giá (giờ Việt Nam)
          <input name="discountStartsAt" type="datetime-local" disabled={disabled}
            defaultValue={startsAt ? localTime.format(new Date(startsAt)).replace(" ", "T") : ""} />
        </label>
        <label>Kết thúc giảm giá (giờ Việt Nam)
          <input name="discountEndsAt" type="datetime-local" disabled={disabled}
            defaultValue={endsAt ? localTime.format(new Date(endsAt)).replace(" ", "T") : ""} />
          <small>Để trống cả hai mốc để giảm giá liên tục.</small>
        </label>
      </>}
      <div className="admin-sale-price">
        <span>Giá bán sau giảm</span>
        <output>{valid ? money(salePrice) : "—"}</output>
      </div>
    </>
  );
}
