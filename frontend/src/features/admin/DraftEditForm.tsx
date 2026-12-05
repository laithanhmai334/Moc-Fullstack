"use client";
import { FormEvent, useEffect, useState } from "react";
import { api, message } from "@/lib/api";
import type { CatalogOption } from "@/types";
import { ProductDescriptionEditor } from "@/components/editor/ProductDescriptionEditor";
import { ProductImageField } from "@/features/admin/ProductImageField";
export type DraftPayload = Record<string, unknown>;
export type DraftPatch = Record<string, string | number | null>;
type Category = { id: number; name: string };

export function initialCategory(payload: DraftPayload) {
  const id = payload.category_id;
  if (typeof id === "number" && id > 0) return String(id);
  const name = String(payload.category_name ?? "").trim();
  return name ? `name:${name}` : "";
}
export function buildDraftPatch(
  data: FormData,
  categories: Category[],
): DraftPatch {
  const patch: DraftPatch = {};
  for (const key of ["sku", "name", "needs_text", "ingredients", "bottle"])
    patch[key] = String(data.get(key) ?? "");
  patch.skins = data.getAll("skins").map(String).join(",");
  patch.description = String(data.get("description") ?? "");
  patch.description_format = String(data.get("descriptionFormat") ?? "plain");
  patch.image_url = String(data.get("imageUrl") ?? "");
  for (const key of ["price_vnd", "stock"]) {
    const raw = String(data.get(key) ?? "").trim();
    const value = raw === "" ? null : Number(raw);
    if (value !== null && (!Number.isSafeInteger(value) || value < 0))
      throw new Error(`${key} phải là số nguyên không âm`);
    patch[key] = value;
  }
  const category = String(data.get("category_id") ?? "");
  if (category.startsWith("name:")) {
    patch.category_id = null;
    patch.category_name = category.slice(5);
  } else {
    const id = category ? Number(category) : null;
    if (id !== null && (!Number.isSafeInteger(id) || id < 1))
      throw new Error("Danh mục không hợp lệ");
    patch.category_id = id;
    patch.category_name =
      id === null
        ? ""
        : (categories.find((c) => c.id === id)?.name ??
          String(data.get("category_name") ?? ""));
  }
  return patch;
}
export function DraftEditForm({
  draft,
  busy,
  onSave,
  onClose,
  onUploading,
}: {
  draft: { id: number; payload: DraftPayload };
  busy: boolean;
  onSave: (patch: DraftPatch) => Promise<void>;
  onClose: () => void;
  onUploading: (value: boolean) => void;
}) {
  const [categories, setCategories] = useState<Category[]>([]);
  const [skins, setSkins] = useState<string[]>([]);
  const [category, setCategory] = useState(() =>
    initialCategory(draft.payload),
  );
  const [categoryLoading, setCategoryLoading] = useState(true);
  const [imageUploading, setImageUploading] = useState(false);
  const [descriptionUploading, setDescriptionUploading] = useState(false);
  const [error, setError] = useState("");
  const uploading = imageUploading || descriptionUploading;
  const disabled = busy || uploading;
  useEffect(() => {
    onUploading(uploading);
  }, [uploading, onUploading]);
  useEffect(() => () => onUploading(false), [onUploading]);
  useEffect(() => {
    let active = true;
    void api<CatalogOption[]>("/skin-types").then(rows => {
      if (active) setSkins(rows.map(row => row.name));
    }).catch(error => { if (active) setError(message(error)); });
    api<Category[]>("/categories")
      .then((rows) => {
        if (!active) return;
        setCategories(rows);
        setCategory((current) => {
          if (!current.startsWith("name:")) return current;
          const match = rows.find((c) => c.name === current.slice(5));
          return match ? String(match.id) : current;
        });
      })
      .catch((e) => {
        if (active)
          setError(
            `Không tải được danh mục: ${message(e)}. Danh mục cũ vẫn được giữ.`,
          );
      })
      .finally(() => {
        if (active) setCategoryLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);
  const text = (key: string) => String(draft.payload[key] ?? "");
  const existingSkins = text("skins")
    .split(",")
    .map((x) => x.trim())
    .filter(Boolean);
  const skinOptions = Array.from(new Set([...skins, ...existingSkins]));
  const legacyCategory =
    category !== "" && !categories.some((c) => String(c.id) === category);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (disabled) return;
    setError("");
    try {
      await onSave(
        buildDraftPatch(new FormData(event.currentTarget), categories),
      );
    } catch (e) {
      setError(message(e));
    }
  }
  return (
    <form className="admin-form draft-edit-form" onSubmit={submit}>
      <h3>Sửa bản nháp #{draft.id}</h3>
      <p className="draft-form-note">
        Có thể lưu dở khi còn thiếu thông tin. Chỉ tạo sản phẩm khi đã đủ dữ
        liệu. Mã nguồn và dữ liệu nguồn ban đầu được giữ nguyên.
      </p>
      {(
        [
          ["sku", "SKU", 50],
          ["name", "Tên sản phẩm", 150],
        ] as const
      ).map(([key, label, max]) => (
        <label key={key}>
          {label}
          <input
            name={key}
            maxLength={max}
            defaultValue={text(key)}
            disabled={disabled}
          />
        </label>
      ))}
      <div className="admin-field draft-description-field">
        <ProductDescriptionEditor
          key={draft.id}
          initialValue={text("description")}
          initialFormat={text("description_format") || "plain"}
          disabled={busy || imageUploading}
          onUploading={setDescriptionUploading}
        />
      </div>
      <fieldset className="draft-skins-field" disabled={disabled}>
        <legend>Loại da (có thể chọn nhiều)</legend>
        <div className="skin-options">
          {skinOptions.map((skin) => (
            <label className="skin-option" key={skin}>
              <input
                type="checkbox"
                name="skins"
                value={skin}
                defaultChecked={existingSkins.includes(skin)}
              />
              <span>
                {skin}
                {!skins.includes(skin) ? " (nhãn cũ)" : ""}
              </span>
            </label>
          ))}
        </div>
      </fieldset>
      <label>
        Nhu cầu (cách nhau dấu phẩy)
        <input
          name="needs_text"
          maxLength={300}
          defaultValue={text("needs_text")}
          disabled={disabled}
        />
      </label>
      <label className="draft-ingredients-field">
        Thành phần
        <textarea
          name="ingredients"
          maxLength={100000}
          rows={5}
          defaultValue={text("ingredients")}
          disabled={disabled}
        />
      </label>
      <label>
        Danh mục
        <select
          name="category_id"
          value={category}
          disabled={disabled || categoryLoading}
          onChange={(e) => setCategory(e.target.value)}
        >
          <option value="">Chưa chọn danh mục</option>
          {legacyCategory && (
            <option value={category}>
              {category.startsWith("name:")
                ? category.slice(5)
                : text("category_name") || `Danh mục #${category}`}{" "}
              (chưa khớp danh mục đang hoạt động)
            </option>
          )}
          {categories.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </select>
        {categoryLoading && <small>Đang tải danh mục…</small>}
      </label>
      <input type="hidden" name="category_name" value={text("category_name")} />
      {/* Disabled selects do not enter FormData. Keep the original category during loading. */}
      {categoryLoading && (
        <input type="hidden" name="category_id" value={category} />
      )}
      <input type="hidden" name="bottle"
        value={["green", "amber", "cream", "sun"].includes(text("bottle")) ? text("bottle") : "green"} />
      <ProductImageField
        initialUrl={text("image_url")}
        disabled={busy || descriptionUploading}
        onUploading={setImageUploading}
      />
      <label>
        Giá (₫)
        <input
          name="price_vnd"
          type="number"
          min={1}
          max={100000000}
          step={1}
          defaultValue={text("price_vnd")}
          disabled={disabled}
        />
      </label>
      <input type="hidden" name="stock" value={text("stock") || "0"} />
      {error && (
        <p className="error draft-form-note" role="alert">
          {error}
        </p>
      )}
      <div className="form-actions">
        <button className="primary" disabled={disabled}>
          {busy ? "Đang lưu…" : "Lưu bản nháp"}
        </button>{" "}
        <button
          type="button"
          className="chip"
          disabled={disabled}
          onClick={onClose}
        >
          Đóng
        </button>
      </div>
    </form>
  );
}
