"use client";

import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { api, json, message } from "@/lib/api";

const path = "/auth/password-reset";

export function PasswordResetForm() {
  const [token, setToken] = useState<string | null | undefined>(undefined);
  const consumedFragment = useRef(false);
  const [available, setAvailable] = useState<boolean>();
  const [busy, setBusy] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    const request = new AbortController();
    function readLink() {
      const value = new URLSearchParams(window.location.hash.slice(1)).get("token");
      if (!value) return;
      request.abort();
      consumedFragment.current = true;
      setToken(value);
      setDone(false);
      setError("");
      window.history.replaceState(window.history.state, "", window.location.pathname + window.location.search);
    }
    window.addEventListener("hashchange", readLink);
    readLink();
    // Strict Mode can run this effect again after readLink has cleared the URL.
    if (!consumedFragment.current) {
      setToken(null);
      void api<{ enabled: boolean }>(path, { signal: request.signal }).then(result => {
        if (!request.signal.aborted) setAvailable(result.enabled);
      }).catch(error => {
        if (!request.signal.aborted) setError(message(error));
      });
    }
    return () => {
      request.abort();
      window.removeEventListener("hashchange", readLink);
    };
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setError("");
    if (token && fields.get("password") !== fields.get("confirmation")) {
      setError("Hai mật khẩu mới không khớp.");
      return;
    }
    setBusy(true);
    try {
      await api<void>(token ? `${path}/confirm` : path,
        json("POST", token ? { token, password: fields.get("password") } : { email: fields.get("email") }));
      setDone(true);
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="form-card">
      <h1>{token ? "Đặt mật khẩu mới" : "Khôi phục mật khẩu"}</h1>
      {token === undefined || (token === null && available === undefined && !error) ? (
        <p role="status">Đang kiểm tra…</p>
      ) : done ? (
        <p role="status">{token ? "Đã đổi mật khẩu. Vui lòng đăng nhập lại."
          : "Nếu email thuộc tài khoản khách hàng đang hoạt động, Mộc sẽ gửi liên kết dùng một lần, có hiệu lực trong 30 phút. Vui lòng chờ 5 phút trước khi yêu cầu gửi lại."}</p>
      ) : token || available ? (
        <form className="form-stack" method="post" onSubmit={submit}>
          {token ? <>
            <label>Mật khẩu mới<input name="password" type="password" required minLength={8} maxLength={72} autoComplete="new-password" /></label>
            <label>Nhập lại mật khẩu mới<input name="confirmation" type="password" required minLength={8} maxLength={72} autoComplete="new-password" /></label>
          </> : <label>Email<input name="email" type="email" required maxLength={254} autoComplete="email" /></label>}
          <button className="primary" disabled={busy}>{busy ? "Đang xử lý…" : token ? "Đổi mật khẩu" : "Gửi liên kết"}</button>
        </form>
      ) : !error ? (
        <p>Khôi phục qua email chưa khả dụng. Vui lòng <Link href="/chinh-sach-bao-mat#lien-he-moc">liên hệ Mộc</Link> để được hỗ trợ.</p>
      ) : null}
      {error && <p role="alert" className="error">{error}</p>}
      {token && error && <a href="/reset-password" className="textlink">Yêu cầu liên kết mới</a>}
      <a href="/login" className="textlink">Quay lại đăng nhập</a>
    </div>
  );
}
