"use client";
import { useEffect, useState } from "react";
import { sanitizeDescription } from "@/components/editor/descriptionHtml";
export function ProductDescription({
  value,
  format = "plain",
  summary = false,
}: {
  value: string;
  format?: string;
  summary?: boolean;
}) {
  const [safe, setSafe] = useState<{ value: string; html: string } | null>(
    null,
  );
  useEffect(() => {
    setSafe({
      value,
      html: format === "html" ? sanitizeDescription(value) : "",
    });
  }, [value, format]);
  if (format !== "html")
    return (
      <p className="moc-description-plain">
        {summary && value.length > 160 ? value.slice(0, 160) + "…" : value}
      </p>
    );
  if (!safe || safe.value !== value) return <p aria-label="Đang tải mô tả" />;
  if (summary) {
    const doc = new DOMParser().parseFromString(safe.html, "text/html");
    const text = (doc.body.textContent || "").replace(/\s+/g, " ").trim();
    return <p>{text.length > 160 ? text.slice(0, 160) + "…" : text}</p>;
  }
  return (
    <div
      className="moc-rich-content moc-product-description"
      dangerouslySetInnerHTML={{ __html: safe.html }}
    />
  );
}
