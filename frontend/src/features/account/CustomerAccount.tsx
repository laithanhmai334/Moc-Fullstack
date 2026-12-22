"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { useStore } from "@/providers/StoreProvider";
import type { CheckoutShipping } from "@/types";
import styles from "./customer-account.module.css";

type ShippingState = "loading" | "error" | "empty" | CheckoutShipping;

function SavedShipping() {
  const { endSession } = useStore();
  const [shipping, setShipping] = useState<ShippingState>("loading");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    api<CheckoutShipping | undefined>("/checkout/shipping", {
      signal: AbortSignal.any([controller.signal, AbortSignal.timeout(15000)]),
    })
      .then((saved) => {
        if (!controller.signal.aborted) setShipping(saved ?? "empty");
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        if (error instanceof ApiError && error.status === 401) {
          endSession();
          return;
        }
        setShipping("error");
      });
    return () => controller.abort();
  }, [attempt, endSession]);

  return (
    <section className={styles.section} aria-labelledby="shipping-heading">
      <h2 id="shipping-heading">Thông tin giao hàng đã lưu</h2>
      {shipping === "loading" && (
        <p role="status">Đang tải thông tin giao hàng…</p>
      )}
      {shipping === "error" && (
        <>
          <p role="alert">Chưa tải được thông tin giao hàng.</p>
          <button
            className="chip"
            type="button"
            onClick={() => {
              setShipping("loading");
              setAttempt((previous) => previous + 1);
            }}
          >
            Thử lại
          </button>
        </>
      )}
      {shipping === "empty" && (
        <p>Chưa có thông tin giao hàng đã lưu. Bạn có thể lưu khi đặt hàng.</p>
      )}
      {typeof shipping === "object" && (
        <dl className={styles.details}>
          <dt>Người nhận</dt>
          <dd>{shipping.recipient}</dd>
          <dt>Số điện thoại</dt>
          <dd>{shipping.phone}</dd>
          <dt>Địa chỉ</dt>
          <dd>{shipping.address}</dd>
          <dt>Khu vực giao hàng</dt>
          <dd>
            {shipping.deliveryZone === "HCM"
              ? "TP. Hồ Chí Minh"
              : "Tỉnh/thành khác"}
          </dd>
        </dl>
      )}
    </section>
  );
}

export function CustomerAccount() {
  const { user } = useStore();
  if (!user) return null;
  if (user.role !== "CUSTOMER") {
    return (
      <div className="form-card">
        <p>Trang này dành cho tài khoản khách hàng.</p>
        <Link
          className="primary"
          href={user.role === "SHIPPER" ? "/shipper" : "/admin"}
        >
          Về trang quản lý
        </Link>
      </div>
    );
  }

  return (
    <div className={styles.account}>
      <section className={styles.section} aria-labelledby="profile-heading">
        <h2 id="profile-heading">Thông tin cá nhân</h2>
        <dl className={styles.details}>
          <dt>Họ và tên</dt>
          <dd>{user.name}</dd>
          <dt>Email</dt>
          <dd>{user.email}</dd>
        </dl>
      </section>
      <SavedShipping key={user.id} />
      <nav className={styles.links} aria-label="Liên kết tài khoản">
        <Link className="chip" href="/orders">
          Đơn hàng của tôi
        </Link>
        <Link className="chip" href="/faults">Lỗi và khiếu nại</Link>
        <Link className="chip" href="/profile">
          Hồ sơ chăm sóc da
        </Link>
      </nav>
    </div>
  );
}
