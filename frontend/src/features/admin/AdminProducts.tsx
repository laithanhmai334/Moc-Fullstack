"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { productGallery } from "@/components/catalog/productImages";
import { ProductDescriptionEditor } from "@/components/editor/ProductDescriptionEditor";
import { api, json, message, money } from "@/lib/api";
import type { CatalogOption, Product, Supplier } from "@/types";
import { ProductImageField } from "./ProductImageField";
import { CatalogImportPanel } from "./CatalogImportPanel";

const PAGE_SIZE = 20;
const blank: Partial<Product> = { price: 100000, active: true };
type Method = "list" | "manual" | "csv";

export function AdminProducts({ create }: { create?: boolean }) {
  const [method, setMethod] = useState<Method>(create ? "manual" : "list");
  const [products, setProducts] = useState<Product[]>();
  const [categories, setCategories] = useState<CatalogOption[]>([]);
  const [skinTypes, setSkinTypes] = useState<CatalogOption[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [editing, setEditing] = useState<Partial<Product>>(blank);
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [imageUploading, setImageUploading] = useState(false);
  const [descriptionUploading, setDescriptionUploading] = useState(false);
  const locked = busy || imageUploading || descriptionUploading;

  async function load() {
    try {
      const [rows, categoryOptions, skinOptions, supplierOptions] = await Promise.all([
        api<Product[]>("/admin/products"),
        api<CatalogOption[]>("/admin/catalog-options/categories"),
        api<CatalogOption[]>("/skin-types"),
        api<Supplier[]>("/admin/suppliers"),
      ]);
      setProducts(rows);
      setCategories(categoryOptions);
      setSkinTypes(skinOptions);
      setSuppliers(supplierOptions);
    } catch (e) {
      setError(message(e));
    }
  }

  useEffect(() => { void load(); }, []);

  function show(next: Method, product: Partial<Product> = blank) {
    setEditing(product);
    setMethod(next);
    setError("");
    setNotice("");
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (locked) return;
    const fields = new FormData(event.currentTarget);
    const data = {
      sku: String(fields.get("sku") ?? "").trim(),
      name: String(fields.get("name") ?? "").trim(),
      description: String(fields.get("description") ?? ""),
      descriptionFormat: fields.get("descriptionFormat"),
      ingredients: String(fields.get("ingredients") ?? "").trim(),
      categoryId: Number(fields.get("categoryId")),
      supplierId: Number(fields.get("supplierId")),
      price: Number(fields.get("price")),
      skins: fields.getAll("skins").map(String).join(","),
      active: fields.has("active"),
      imageUrl: String(fields.get("imageUrl") ?? "").trim(),
      galleryImageUrls: fields.has("galleryEdited") ? fields.getAll("galleryImageUrls").map(String) : undefined,
    };
    if (!data.skins || data.skins.length > 200 || (!editing.id && !data.imageUrl) || data.description.length > 20000) {
      setError(!editing.id && !data.imageUrl ? "Chọn ảnh cho sản phẩm mới."
        : "Chọn ít nhất một loại da. Loại da tối đa 200 ký tự, mô tả tối đa 20.000 ký tự.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const saved = await api<Product>("/admin/products" + (editing.id ? "/" + editing.id : ""),
        json(editing.id ? "PUT" : "POST", data));
      setProducts(rows => rows?.some(p => p.id === saved.id)
        ? rows.map(p => p.id === saved.id ? saved : p) : [...(rows ?? []), saved]);
      setNotice(editing.id ? "Đã lưu sản phẩm." : "Đã tạo sản phẩm. Có thể lập phiếu nhập để bổ sung tồn kho.");
      setMethod("list");
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  async function activateAll() {
    setBusy(true);
    setError("");
    try {
      const result = await api<{ message: string }>("/admin/products/activate-all", json("POST", {}));
      setNotice(result.message);
      await load();
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  const keyword = query.trim().toLocaleLowerCase("vi-VN");
  const matches = (products ?? []).filter(product => [product.name, product.sku, product.category, product.supplier?.name ?? ""]
    .some(value => value.toLocaleLowerCase("vi-VN").includes(keyword)));
  const currentPage = Math.min(page, Math.max(0, Math.ceil(matches.length / PAGE_SIZE) - 1));
  const selectedSkins = (editing.skins ?? "").split(",").map(value => value.trim()).filter(Boolean);
  const skinOptions = Array.from(new Set([...skinTypes.map(option => option.name), ...selectedSkins]));
  const gallery = productGallery({ sku: editing.sku ?? "", imageUrl: editing.imageUrl, galleryImageUrls: editing.galleryImageUrls });

  return (
    <section aria-labelledby="admin-products-title" className="dashboard-section">
      <h2 id="admin-products-title">Sản phẩm</h2>
      <div className="dashboard-toolbar" aria-label="Cách thêm sản phẩm">
        <button className={method === "manual" ? "chip active" : "chip"} disabled={locked}
          aria-pressed={method === "manual"} onClick={() => show("manual")}>+ Thêm thủ công</button>
        <button className={method === "csv" ? "chip active" : "chip"} disabled={locked}
          aria-pressed={method === "csv"} onClick={() => show(method === "csv" ? "list" : "csv")}>Nhập từ CSV</button>
      </div>
      {notice && <p role="status">{notice} {notice.startsWith("Đã tạo") && <Link className="textlink" href="/admin?tab=stock">Lập phiếu nhập</Link>}</p>}
      {error && <p className="error" role="alert">{error} {!products && <button className="chip" onClick={() => void load()}>Thử lại</button>}</p>}
      {method === "manual" && (
        <form className="admin-form dashboard-product-form" key={editing.id ?? "new"} onSubmit={save}>
          <h3>{editing.id ? "Sửa sản phẩm #" + editing.id : "Thêm sản phẩm thủ công"}</h3>
          <label>SKU<input name="sku" required maxLength={50} defaultValue={editing.sku} disabled={locked} /></label>
          <label>Tên sản phẩm<input name="name" required maxLength={150} defaultValue={editing.name} disabled={locked} /></label>
          <label>Danh mục
            <select name="categoryId" required defaultValue={editing.categoryId ?? ""} disabled={locked}>
              <option value="" disabled>Chọn danh mục</option>
              {categories.filter(option => option.active || option.id === editing.categoryId).map(option => (
                <option key={option.id} value={option.id}>{option.name}{option.active ? "" : " (đã ẩn)"}</option>
              ))}
            </select>
          </label>
          <label>Nhà cung cấp
            <select name="supplierId" required defaultValue={editing.supplier?.id ?? ""} disabled={locked || !suppliers.length}>
              <option value="" disabled>Chọn nhà cung cấp</option>
              {suppliers.map(supplier => <option key={supplier.id} value={supplier.id}>{supplier.name}</option>)}
            </select>
          </label>
          <label>Giá bán (₫)<input name="price" type="number" min={1} max={100000000} required defaultValue={editing.price} disabled={locked} /></label>
          <fieldset className="dashboard-span">
            <legend>Loại da</legend>
            <div className="skin-options">
              {skinOptions.map(skin => (
                <label className="skin-option" key={skin}>
                  <input type="checkbox" name="skins" value={skin} defaultChecked={selectedSkins.includes(skin)} disabled={locked} />{skin}
                </label>
              ))}
            </div>
          </fieldset>
          <div className="dashboard-span">Mô tả
            <ProductDescriptionEditor initialValue={editing.description ?? ""}
              initialFormat={editing.descriptionFormat ?? "plain"} disabled={busy || imageUploading} onUploading={setDescriptionUploading} />
          </div>
          <label className="dashboard-span">Thành phần
            <textarea name="ingredients" required maxLength={100000} defaultValue={editing.ingredients} disabled={locked} />
          </label>
          <div className="dashboard-span">
            <ProductImageField initialUrl={editing.imageUrl || gallery[0]?.src || ""}
              initialGallery={editing.galleryImageUrls ?? gallery.slice(1).map(image => image.src)}
              disabled={busy || descriptionUploading} onUploading={setImageUploading} />
          </div>
          <label className="check">
            <input type="checkbox" name="active" defaultChecked={editing.active} disabled={locked} /> Hiển thị bán
          </label>
          <p className="dashboard-span">{editing.id ? "Tồn hiện tại: " + editing.stock : "Sản phẩm mới có tồn kho bằng 0."} <Link className="textlink" href="/admin?tab=stock">Phiếu nhập kho</Link></p>
          <div className="dashboard-toolbar dashboard-span">
            <button className="primary" disabled={locked || !suppliers.length}>{busy ? "Đang lưu…" : "Lưu sản phẩm"}</button>
            <button type="button" className="chip" disabled={locked} onClick={() => show("list")}>Đóng</button>
          </div>
        </form>
      )}
      {method === "csv" && <CatalogImportPanel onPublished={() => { void load(); }} />}
      <div className="dashboard-toolbar">
        <label>Tìm sản phẩm<input type="search" value={query} maxLength={100} placeholder="Tên, SKU, danh mục hoặc nhà cung cấp"
          onChange={event => { setQuery(event.target.value); setPage(0); }} /></label>
        <button type="button" className="chip" disabled={locked || !products?.some(p => !p.active)}
          onClick={() => void activateAll()}>Hiển thị tất cả</button>
      </div>
      {!products && !error && <p role="status">Đang tải sản phẩm…</p>}
      {products && (
        <DashboardTable label="Danh sách sản phẩm" columns={["Sản phẩm / SKU", "Danh mục", "Nhà cung cấp", "Giá bán", "Tồn kho", "Hiển thị", "Thao tác"]} wide>
          {matches.slice(currentPage * PAGE_SIZE, (currentPage + 1) * PAGE_SIZE).map(p => (
            <tr key={p.id}>
              <th scope="row"><strong>{p.name}</strong><small>{p.sku}</small></th>
              <td>{p.category}</td><td>{p.supplier?.name ?? "—"}</td><td className="dashboard-number">{money(p.price)}</td><td className="dashboard-number">{p.stock}</td>
              <td>{p.active ? "Đang bán" : "Đã ẩn"}</td>
              <td><div className="dashboard-row-actions">
                {p.active && <Link className="chip" href={"/products/" + p.id}>Xem</Link>}
                <button className="chip" disabled={locked} onClick={() => {
                  show("manual", p);
                  document.getElementById("admin-products-title")?.scrollIntoView({ block: "start" });
                }}>Sửa</button>
              </div></td>
            </tr>
          ))}
          {!matches.length && <tr><td colSpan={7}>Không có sản phẩm phù hợp.</td></tr>}
        </DashboardTable>
      )}
      <DashboardPager label="Phân trang sản phẩm" page={currentPage} more={matches.length > (currentPage + 1) * PAGE_SIZE}
        onPage={setPage} busy={locked} />
    </section>
  );
}
