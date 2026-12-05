import Link from "next/link";
import { getProducts } from "@/lib/public-catalog";
import { ProductCard } from "@/components/catalog/ProductCard";

export async function Catalog() {
  const data = await getProducts(new URLSearchParams({ size: "8" })).catch(() => null);
  return (
    <section id="products">
      <div className="sectionhead catalog-heading">
        <div>
          <span className="eyebrow">THE DAILY ESSENTIALS</span>
          <h2>Khám phá sản phẩm</h2>
          <p>Bắt đầu từ những bước nhỏ, tìm sản phẩm bạn yêu.</p>
        </div>

        <Link href="/products" className="catalog-view-all">
          Xem tất cả →
        </Link>
      </div>

      {!data ? (
        <p className="error" role="alert">
          Không tải được sản phẩm. <a href="/">Thử lại</a>
        </p>
      ) : !data.items.length ? (
        <p className="empty">Chưa có sản phẩm.</p>
      ) : (
        <div className="grid">
          {data.items.map((product) => (
            <ProductCard key={product.id} product={product} />
          ))}
        </div>
      )}
    </section>
  );
}
