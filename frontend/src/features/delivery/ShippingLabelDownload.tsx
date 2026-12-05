"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useState } from "react";
import { apiPdf, ApiError, message } from "@/lib/api";

export function ShippingLabelDownload({ path, filename, label, className }: {
  path: string;
  filename: string;
  label: string;
  className: string;
}) {
  const pathname = usePathname();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [needsLogin, setNeedsLogin] = useState(false);

  async function download() {
    if (busy) return;
    setBusy(true);
    setError("");
    setNeedsLogin(false);
    try {
      const file = await apiPdf(path);
      const url = URL.createObjectURL(file);
      const link = document.createElement("a");
      link.href = url;
      link.download = filename;
      document.body.append(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10000);
    } catch (error) {
      const unauthorized = error instanceof ApiError && error.status === 401;
      setNeedsLogin(unauthorized);
      setError(unauthorized ? "Không xác thực được phiên đăng nhập để tải mã vận đơn." : message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <button type="button" className={className} disabled={busy} onClick={() => void download()}>
        <span aria-hidden="true">↓</span> {busy ? "Đang tải PDF…" : label}
      </button>
      {error && <p className="error" role="alert">
        {error} {needsLogin && <Link className="textlink" href={{ pathname: "/login", query: { next: pathname } }}>
          Đăng nhập lại
        </Link>}
      </p>}
    </div>
  );
}
