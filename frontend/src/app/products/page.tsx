import Form from "next/form";
import Link from "next/link";
import { ProductCard } from "@/components/catalog/ProductCard";
import { getCategories, getProducts, getSkinTypes } from "@/lib/public-catalog";

const PAGE_SIZE = 20;
const sorts = {
  default: "Mặc định",
  price_asc: "Giá: thấp đến cao",
  price_desc: "Giá: cao đến thấp",
  name_asc: "Tên: A–Z",
};

export default async function ProductsPage({ searchParams }: PageProps<"/products">) {
  const query = await searchParams;
  const keyword = typeof query.q === "string" ? query.q.trim().slice(0, 100) : "";
  const category = typeof query.categoryId === "string" && /^[1-9]\d{0,14}$/.test(query.categoryId)
    ? query.categoryId : "";
  const skin = typeof query.skin === "string" && query.skin.length <= 40 ? query.skin : "";
  const sort = typeof query.sort === "string" && Object.hasOwn(sorts, query.sort)
    ? query.sort as keyof typeof sorts : "default";
  const page = typeof query.page === "string" && /^\d{1,9}$/.test(query.page) ? Number(query.page) : 0;
  const params = new URLSearchParams();
  if (keyword) params.set("q", keyword);
  if (category) params.set("categoryId", category);
  if (skin) params.set("skin", skin);
  if (sort !== "default") params.set("sort", sort);

  function pageLink(index: number) {
    const target = new URLSearchParams(params);
    if (index > 0) target.set("page", String(index));
    return target.size ? `/products?${target}` : "/products";
  }

  const apiParams = new URLSearchParams(params);
  apiParams.set("page", String(page));
  apiParams.set("size", String(PAGE_SIZE));
  const [categories, data, skinTypes] = await Promise.all([
    getCategories().catch(() => null),
    getProducts(apiParams).catch(() => null),
    getSkinTypes().catch(() => null),
  ]);
  const totalPages = Math.ceil((data?.total ?? 0) / PAGE_SIZE);
  const categoryName = categories?.find(item => String(item.id) === category)?.name;
  const active = [categoryName, skin, sort !== "default" ? sorts[sort] : ""].filter(Boolean).join(" · ");

  return (
    <main className="products-page">
      <h1>Khám phá sản phẩm</h1>
      <Form action="/products" className="products-toolbar" key={params.toString()}>
        <div className="products-search">
          <input aria-label="Tìm kiếm sản phẩm" name="q" type="search" maxLength={100}
            placeholder="Nhập tên sản phẩm…" defaultValue={keyword} />
          <button type="submit" className="primary">Tìm kiếm</button>
        </div>
        <details className="products-filters">
          <summary>Bộ lọc và sắp xếp{active && ` · ${active}`}</summary>
          <div className="products-filter-fields">
            <label>Danh mục
              <select name="categoryId" defaultValue={category}>
                <option value="">Tất cả danh mục</option>
                {categories?.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
              </select>
            </label>
            <label>Loại da
              <select name="skin" defaultValue={skin}>
                <option value="">Tất cả loại da</option>
                {skin && !skinTypes?.some(option => option.name === skin) && <option value={skin}>{skin}</option>}
                {skinTypes?.map(type => <option key={type.id} value={type.name}>{type.name}</option>)}
              </select>
            </label>
            <label>Sắp xếp
              <select name="sort" defaultValue={sort}>
                {Object.entries(sorts).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </select>
            </label>
            <button type="submit" className="chip">Áp dụng</button>
          </div>
        </details>
        {(params.size > 0 || page > 0) && <Link className="textlink" href="/products">Xóa bộ lọc</Link>}
      </Form>

      {!skinTypes && <p role="alert">Không tải được loại da. <a href={pageLink(page)}>Thử lại</a></p>}
      {!categories && <p role="alert">Không tải được danh mục. <a href={pageLink(page)}>Thử lại</a></p>}
      {!data ? (
        <p className="error" role="alert">Không tải được sản phẩm. <a href={pageLink(page)}>Thử lại</a></p>
      ) : (
        <>
          <p className="muted" role="status">Tìm thấy {data.total} sản phẩm</p>
          {data.items.length > 0 ? (
            <div className="grid">
              {data.items.map(product => <ProductCard key={product.id} product={product} catalogHref={pageLink(page)} />)}
            </div>
          ) : <p className="empty">Không tìm thấy sản phẩm phù hợp.</p>}
          {totalPages > 1 && page < totalPages && (
            <nav className="pagination" aria-label="Phân trang sản phẩm">
              {page > 0 && <Link className="chip" href={pageLink(page - 1)}>← Trước</Link>}
              <span>Trang {page + 1} / {totalPages}</span>
              {page + 1 < totalPages && <Link className="chip" href={pageLink(page + 1)}>Sau →</Link>}
            </nav>
          )}
          {page > 0 && page >= totalPages && <Link href={pageLink(0)}>Quay lại trang đầu</Link>}
        </>
      )}
    </main>
  );
}
