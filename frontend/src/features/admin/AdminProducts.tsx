"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { ProductImageFrame } from "@/components/catalog/ProductImage";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { productGallery } from "@/components/catalog/productImages";
import { ProductDescriptionEditor } from "@/components/editor/ProductDescriptionEditor";
import { api, json, message, money } from "@/lib/api";
import type { CatalogOption, Product, Supplier } from "@/types";
import { ProductImageField } from "./ProductImageField";
import { CatalogImportPanel } from "./CatalogImportPanel";
import { ProductPricingFields } from "./ProductPricingFields";
import { SkuField } from "./SkuField";
import styles from "./admin-workspace.module.css";

import { useLocalTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";

const PAGE_SIZE = 20;
const productFields: FilterField<Product>[] = [
  ["Tên sản phẩm", "text", row => row.name],
  ["SKU", "text", row => row.sku],
  ["Danh mục", "text", row => row.category],
  ["Nhà cung cấp", "text", row => row.supplier?.name],
  ["Giá nhập", "number", row => row.costPrice],
  ["Giá niêm yết", "number", row => row.listPrice ?? row.price],
  ["Giảm giá (%)", "number", row => row.discountPercent ?? 0],
  ["Giá bán", "number", row => row.price],
  ["Tồn kho", "number", row => row.stock],
  ["Hiển thị", "choice", row => row.active, { true: "Đang bán", false: "Đã ẩn" }],
];
const blank: Partial<Product> = { listPrice: 100000, active: true };
type Method = "list" | "manual" | "csv";

function purchaseHref(id?: number) {
  return id ? `/admin?tab=purchases&productId=${id}` : "/admin?tab=purchases";
}

type PurchaseCreation = {
  supplier: Supplier;
  onCreated: (product: Product) => void;
  onCancel: () => void;
};

export function AdminProducts({ create, purchase }: { create?: boolean; purchase?: PurchaseCreation }) {
  const [method, setMethod] = useState<Method>(create ? "manual" : "list");
  const [products, setProducts] = useState<Product[]>();
  const [categories, setCategories] = useState<CatalogOption[]>([]);
  const [skinTypes, setSkinTypes] = useState<CatalogOption[]>([]);
  const [suppliers, setSuppliers] = useState<Supplier[]>([]);
  const [editing, setEditing] = useState<Partial<Product>>(blank);
  const [categoryId, setCategoryId] = useState("");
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
        purchase ? [] : api<Product[]>("/admin/products"),
        api<CatalogOption[]>("/admin/catalog-options/categories"),
        api<CatalogOption[]>("/skin-types"),
        purchase ? [purchase.supplier] : api<Supplier[]>("/admin/suppliers"),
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
    setCategoryId(String(product.categoryId ?? ""));
    setMethod(next);
    setError("");
    setNotice("");
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (locked) return;
    const fields = new FormData(event.currentTarget);
    const start = fields.get("discountStartsAt");
    const end = fields.get("discountEndsAt");
    if (Boolean(start) !== Boolean(end) || (start && end && String(start) >= String(end))) {
      setError("Nhập đủ hai mốc giảm giá và chọn giờ kết thúc sau giờ bắt đầu.");
      return;
    }
    const data = {
      discountStartsAt: start ? start + ":00+07:00" : null,
      discountEndsAt: end ? end + ":00+07:00" : null,
      sku: String(fields.get("sku") ?? "").trim(),
      name: String(fields.get("name") ?? "").trim(),
      description: String(fields.get("description") ?? ""),
      descriptionFormat: fields.get("descriptionFormat"),
      ingredients: String(fields.get("ingredients") ?? "").trim(),
      categoryId: Number(fields.get("categoryId")),
      supplierId: purchase?.supplier.id ?? Number(fields.get("supplierId")),
      costPrice: Number(fields.get("costPrice")),
      listPrice: Number(fields.get("listPrice")),
      discountPercent: Number(fields.get("discountPercent")),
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
      if (purchase) return purchase.onCreated(saved);
      setProducts(rows => rows?.some(p => p.id === saved.id)
        ? rows.map(p => p.id === saved.id ? saved : p) : [...(rows ?? []), saved]);
      setEditing(saved);
      setNotice(editing.id ? "Đã lưu sản phẩm." : "Đã tạo sản phẩm. Có thể lập đơn mua cho sản phẩm này.");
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
  const searched = products?.filter(product => [product.name, product.sku, product.category, product.supplier?.name ?? ""]
    .some(value => value.toLocaleLowerCase("vi-VN").includes(keyword)));
  const advanced = useLocalTableFilter("sản phẩm", productFields, searched, () => setPage(0));
  const matches = advanced.rows ?? [];
  const currentPage = Math.min(page, Math.max(0, Math.ceil(matches.length / PAGE_SIZE) - 1));
  const selectedSkins = (editing.skins ?? "").split(",").map(value => value.trim()).filter(Boolean);
  const skinOptions = Array.from(new Set([...skinTypes.map(option => option.name), ...selectedSkins]));
  const gallery = productGallery({ sku: editing.sku ?? "", imageUrl: editing.imageUrl, galleryImageUrls: editing.galleryImageUrls });

  const editor = (
    <>
      {error && <p className="error" role="alert">{error} {!products && <button className="chip" onClick={() => void load()}>Thử lại</button>}</p>}
      {(purchase || method === "manual") && (
        <form className="admin-form dashboard-product-form" key={editing.id ?? "new"} onSubmit={save}>
          <h3>{purchase ? "Tạo sản phẩm mới" : editing.id ? "Sửa sản phẩm #" + editing.id : "Thêm sản phẩm thủ công"}</h3>
          <SkuField categoryId={categoryId} initialValue={editing.sku} disabled={locked} required />
          <label>Tên sản phẩm<input name="name" required maxLength={150} defaultValue={editing.name} disabled={locked} /></label>
          <label>Danh mục
            <select name="categoryId" required value={categoryId} onChange={event => setCategoryId(event.target.value)} disabled={locked}>
              <option value="" disabled>Chọn danh mục</option>
              {categories.filter(option => option.active || option.id === editing.categoryId).map(option => (
                <option key={option.id} value={option.id}>{option.name}{option.active ? "" : " (đã ẩn)"}</option>
              ))}
            </select>
          </label>
          <label>Nhà cung cấp
            <select name="supplierId" required defaultValue={purchase?.supplier.id ?? editing.supplier?.id ?? ""} disabled={!!purchase || locked || !suppliers.length}>
              <option value="" disabled>Chọn nhà cung cấp</option>
              {suppliers.map(supplier => <option key={supplier.id} value={supplier.id}>{supplier.name}</option>)}
            </select>
          </label>
          <ProductPricingFields list={editing.listPrice ?? editing.price}
            cost={editing.costPrice ?? (editing.price == null ? undefined : Math.floor(editing.price * 70 / 100))}
            startsAt={editing.discountStartsAt} endsAt={editing.discountEndsAt}
            discount={editing.discountPercent} disabled={locked} />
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
          <p className="dashboard-span">{editing.id ? "Tồn hiện tại: " + editing.stock : "Sản phẩm mới có tồn kho bằng 0."} {!purchase && !!editing.id && <Link className="textlink" href={purchaseHref(editing.id)}>Lập đơn mua</Link>}</p>
          <div className="dashboard-toolbar dashboard-span">
            <button className="primary" disabled={locked || !suppliers.length}>{busy ? "Đang lưu…" : purchase ? "Lưu và thêm vào đơn mua" : "Lưu sản phẩm"}</button>
            <button type="button" className="chip" disabled={locked} onClick={purchase?.onCancel ?? (() => show("list"))}>{purchase ? "Quay lại đơn mua" : "Đóng"}</button>
          </div>
        </form>
      )}
    </>
  );
  if (purchase) return editor;

  return (
    <section aria-labelledby="admin-products-title" className="dashboard-section">
      <h2 id="admin-products-title">Sản phẩm</h2>
      <div className="dashboard-toolbar" aria-label="Cách thêm sản phẩm">
        <button className={method === "manual" ? "chip active" : "chip"} disabled={locked}
          aria-pressed={method === "manual"} onClick={() => show("manual")}>+ Thêm thủ công</button>
        <button className={method === "csv" ? "chip active" : "chip"} disabled={locked}
          aria-pressed={method === "csv"} onClick={() => show(method === "csv" ? "list" : "csv")}>Nhập từ CSV</button>
      </div>
      {notice && <p role="status">{notice} {notice.startsWith("Đã tạo") && <Link className="textlink" href={purchaseHref(editing.id)}>Lập đơn mua</Link>}</p>}
      {editor}
      {method === "csv" && <CatalogImportPanel onPublished={() => { void load(); }} />}
      <div className="dashboard-toolbar">
        <label>Tìm sản phẩm<input type="search" value={query} maxLength={100} placeholder="Tên, SKU, danh mục hoặc nhà cung cấp"
          onChange={event => { setQuery(event.target.value); setPage(0); }} /></label>
        <button type="button" className="chip" disabled={locked || !products?.some(p => !p.active)}
          onClick={() => void activateAll()}>Hiển thị tất cả</button>
      </div>
      {advanced.control}
      {!products && !error && <p role="status">Đang tải sản phẩm…</p>}
      {products && (
        <DashboardTable label="Danh sách sản phẩm" className="dashboard-product-table" columns={["Sản phẩm / SKU", "Danh mục", "Nhà cung cấp", "Giá nhập", "Giá niêm yết", "Giảm giá", "Giá bán", "Tồn kho", "Hiển thị", "Thao tác"]} wide>
          {matches.slice(currentPage * PAGE_SIZE, (currentPage + 1) * PAGE_SIZE).map(p => (
            <tr key={p.id}>
              <th scope="row">
                <div className={styles.productIdentity}>
                  <div className={styles.productThumbnail}>
                    <ProductImageFrame product={p} image={productGallery(p)[0]} />
                  </div>
                  <div>
                    <strong className={styles.productName}>{p.name}</strong>
                    <small>{p.sku}</small>
                  </div>
                </div>
              </th>
              <td>{p.category}</td><td>{p.supplier?.name ?? "—"}</td>
              <td className="dashboard-number">{p.costPrice == null ? "—" : money(p.costPrice)}</td>
              <td className="dashboard-number">{money(p.listPrice ?? p.price)}</td>
              <td className="dashboard-number">{p.discountPercent ?? 0}%
                {p.discountStartsAt && p.discountEndsAt && <div><small>
                  {Date.parse(p.discountEndsAt) <= Date.now() ? "Đã hết hạn" :
                    Date.parse(p.discountStartsAt) > Date.now() ? "Sắp diễn ra" : "Đang giảm"}
                </small></div>}
              </td>
              <td className="dashboard-number">{money(p.price)}</td><td className="dashboard-number">{p.stock}</td>
              <td>{p.active ? "Đang bán" : "Đã ẩn"}</td>
              <td><div className="dashboard-row-actions">
                <Link className="chip" href={purchaseHref(p.id)}>Lập đơn mua</Link>
                {p.active && (
                  <Link className="chip" href={{ pathname: `/products/${p.id}`, query: { from: "/admin" } }}>
                    Xem
                  </Link>
                )}
                <button className="chip" disabled={locked} onClick={() => {
                  show("manual", p);
                  document.getElementById("admin-products-title")?.scrollIntoView({ block: "start" });
                }}>Sửa</button>
              </div></td>
            </tr>
          ))}
          {!advanced.active && !matches.length && <tr><td colSpan={10}>Không có sản phẩm phù hợp.</td></tr>}
        </DashboardTable>
      )}
      <DashboardPager label="Phân trang sản phẩm" page={currentPage} more={matches.length > (currentPage + 1) * PAGE_SIZE}
        onPage={setPage} busy={locked} />
    </section>
  );
}
