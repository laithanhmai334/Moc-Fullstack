"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message, money } from "@/lib/api";
import type { AdminAdvertisement, Product } from "@/types";

const endpoint = "/admin/advertisements";
const timeZone = "Asia/Ho_Chi_Minh";
const displayTime = new Intl.DateTimeFormat("vi-VN", {
  timeZone,
  dateStyle: "short",
  timeStyle: "short",
});
const inputTime = new Intl.DateTimeFormat("sv-SE", {
  timeZone,
  dateStyle: "short",
  timeStyle: "short",
  hourCycle: "h23",
});
const statusLabels: Record<AdminAdvertisement["status"], string> = {
  UPCOMING: "Sắp diễn ra",
  ACTIVE: "Trong lịch",
  EXPIRED: "Đã kết thúc",
  HIDDEN: "Sản phẩm đang ẩn",
};

export function AdminAdvertisements() {
  const [products, setProducts] = useState<Product[]>();
  const [ads, setAds] = useState<AdminAdvertisement[]>();
  const [editing, setEditing] = useState<AdminAdvertisement>();
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [loadError, setLoadError] = useState("");
  const [saveError, setSaveError] = useState("");
  const [notice, setNotice] = useState("");
  const productField = useRef<HTMLSelectElement>(null);
  const activeProducts = products?.filter((product) => product.active) ?? [];

  useEffect(() => {
    const controller = new AbortController();
    const options = { signal: controller.signal };
    void Promise.all([
      api<Product[]>("/admin/products", options),
      api<AdminAdvertisement[]>(endpoint, options),
    ])
      .then(([catalog, rows]) => {
        setProducts(catalog);
        setAds(rows);
      })
      .catch((error) => {
        if (!controller.signal.aborted) setLoadError(message(error));
      });
    return () => controller.abort();
  }, [revision]);

  useEffect(() => {
    if (editing) productField.current?.focus();
  }, [editing]);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const data = new FormData(form);
    const startsAt = `${data.get("startsAt")}:00+07:00`;
    const endsAt = `${data.get("endsAt")}:00+07:00`;
    setSaveError("");
    setNotice("");
    if (Date.parse(endsAt) <= Date.parse(startsAt)) {
      setSaveError("Giờ kết thúc phải sau giờ bắt đầu.");
      return;
    }

    setBusy(true);
    try {
      const ad = await api<AdminAdvertisement>(
        editing ? `${endpoint}/${editing.id}` : endpoint,
        json(editing ? "PUT" : "POST", {
          productId: Number(data.get("productId")),
          advertisedPrice: Number(data.get("advertisedPrice")),
          startsAt,
          endsAt,
        }),
      );
      setAds((rows) => [ad, ...(rows ?? []).filter((row) => row.id !== ad.id)]);
      setRevision((value) => value + 1);
      setNotice(editing ? "Đã cập nhật quảng cáo." : "Đã thêm quảng cáo.");
      form.reset();
      setEditing(undefined);
    } catch (error) {
      setSaveError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section
      className="dashboard-section"
      aria-labelledby="advertisements-title"
    >
      <h2 id="advertisements-title">Quảng cáo trang chủ</h2>
      <p>
        Trang chủ ưu tiên quảng cáo đang trong lịch có giờ bắt đầu gần nhất.
      </p>
      {loadError && (
        <p className="error" role="alert">
          {loadError}{" "}
          <button
            type="button"
            className="chip"
            onClick={() => {
              setLoadError("");
              setRevision((value) => value + 1);
            }}
          >
            Tải lại dữ liệu
          </button>
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
      {products && !activeProducts.length && (
        <p>Để thêm quảng cáo, hãy bật hiển thị ít nhất một sản phẩm.</p>
      )}
      <form
        className="dashboard-form"
        key={editing?.id ?? "new"}
        onSubmit={save}
      >
        <label>
          Sản phẩm
          <select
            name="productId"
            ref={productField}
            required
            defaultValue={editing?.productId ?? ""}
            disabled={busy || (!activeProducts.length && !editing)}
          >
            <option value="">Chọn sản phẩm</option>
            {editing &&
              !activeProducts.some(
                (product) => product.id === editing.productId,
              ) && (
                <option value={editing.productId}>
                  {editing.sku} · {editing.productName} (đang ẩn)
                </option>
              )}
            {activeProducts.map((product) => (
              <option key={product.id} value={product.id}>
                {product.sku} · {product.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Giá quảng cáo (₫)
          <input
            name="advertisedPrice"
            type="number"
            min="1"
            max={Number.MAX_SAFE_INTEGER}
            step="1"
            required
            disabled={busy}
            defaultValue={editing?.advertisedPrice}
            aria-describedby="advertisement-price-help"
          />
        </label>
        <small id="advertisement-price-help">
          Giá này hiển thị trong khung quảng cáo. Khi đặt hàng, hệ thống dùng
          giá bán của sản phẩm.
        </small>
        <label>
          Bắt đầu (giờ Việt Nam)
          <input
            name="startsAt"
            type="datetime-local"
            required
            disabled={busy}
            defaultValue={
              editing &&
              inputTime.format(new Date(editing.startsAt)).replace(" ", "T")
            }
          />
        </label>
        <label>
          Kết thúc (giờ Việt Nam)
          <input
            name="endsAt"
            type="datetime-local"
            required
            disabled={busy}
            defaultValue={
              editing &&
              inputTime.format(new Date(editing.endsAt)).replace(" ", "T")
            }
          />
        </label>
        {saveError && (
          <p className="error" role="alert">
            {saveError}
          </p>
        )}
        <div className="actions">
          <button
            className="primary"
            disabled={busy || (!activeProducts.length && !editing)}
          >
            {busy ? "Đang lưu…" : editing ? "Lưu thay đổi" : "Thêm quảng cáo"}
          </button>
          {editing && (
            <button
              type="button"
              className="chip"
              disabled={busy}
              onClick={() => {
                setEditing(undefined);
                setSaveError("");
              }}
            >
              Hủy chỉnh sửa
            </button>
          )}
        </div>
      </form>
      {!ads && !loadError && <p role="status">Đang tải quảng cáo…</p>}
      {ads?.length === 0 && <p>Chưa có quảng cáo.</p>}
      {!!ads?.length && (
        <DashboardTable
          wide
          label="Lịch quảng cáo"
          columns={[
            "Sản phẩm",
            "Giá quảng cáo",
            "Bắt đầu",
            "Kết thúc",
            "Trạng thái",
            "Thao tác",
          ]}
        >
          {ads.map((ad) => (
            <tr key={ad.id}>
              <td>
                {ad.productName}
                <small> {ad.sku}</small>
              </td>
              <td>{money(ad.advertisedPrice)}</td>
              <td>
                <time dateTime={ad.startsAt}>
                  {displayTime.format(new Date(ad.startsAt))}
                </time>
              </td>
              <td>
                <time dateTime={ad.endsAt}>
                  {displayTime.format(new Date(ad.endsAt))}
                </time>
              </td>
              <td>{statusLabels[ad.status]}</td>
              <td>
                <button
                  type="button"
                  className="chip"
                  aria-label={`Sửa quảng cáo ${ad.productName}`}
                  disabled={busy}
                  onClick={() => {
                    setEditing(ad);
                    setSaveError("");
                    setNotice("");
                  }}
                >
                  Chỉnh sửa
                </button>
              </td>
            </tr>
          ))}
        </DashboardTable>
      )}
    </section>
  );
}
