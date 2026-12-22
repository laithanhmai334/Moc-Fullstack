"use client";

import { useEffect, useId, useRef, useState } from "react";
import { api, message } from "@/lib/api";

export function SkuField({ initialValue, categoryId, disabled, required }: {
  initialValue?: string;
  categoryId: string;
  disabled: boolean;
  required?: boolean;
}) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const request = useRef<AbortController | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const canSuggest = /^[1-9][0-9]*$/.test(categoryId);

  useEffect(() => {
    setBusy(false);
    setError("");
    return () => {
      request.current?.abort();
      request.current = null;
    };
  }, [categoryId]);

  async function suggest() {
    if (!input.current || request.current) return;
    const current = input.current.value;
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    setError("");
    try {
      const { sku } = await api<{ sku: string }>("/admin/products/sku-suggestion?categoryId=" + categoryId,
        { signal: controller.signal });
      if (!controller.signal.aborted && input.current?.value === current) {
        input.current.value = sku;
        input.current.focus();
      }
    } catch (e) {
      if (!controller.signal.aborted) setError(message(e));
    } finally {
      if (request.current === controller) {
        request.current = null;
        setBusy(false);
      }
    }
  }

  return (
    <div className="admin-sku-field">
      <label htmlFor={id}>SKU</label>
      <div className="admin-sku-control">
        <input id={id} ref={input} name="sku" maxLength={50} defaultValue={initialValue} required={required}
          disabled={disabled} aria-describedby={error || !canSuggest ? id + "-hint" : undefined} />
        <button type="button" className="chip" onClick={() => void suggest()} disabled={disabled || busy || !canSuggest}>
          {busy ? "Đang lấy mã…" : "Gợi ý SKU"}
        </button>
      </div>
      {error ? <small id={id + "-hint"} className="error" role="alert">{error}</small> :
        !canSuggest && <small id={id + "-hint"}>Chọn danh mục để gợi ý SKU.</small>}
    </div>
  );
}
