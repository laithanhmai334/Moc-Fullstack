import Link from "next/link";
import { notFound } from "next/navigation";
import { money } from "@/lib/api";
import { isLongId } from "@/lib/ids";
import { getProduct } from "@/lib/public-catalog";
import { ProductGallery } from "@/components/catalog/ProductGallery";
import { ProductStory } from "@/components/catalog/ProductStory";
import { ProductRating } from "@/components/catalog/ProductRating";
import { ProductPurchaseControls } from "@/components/catalog/ProductPurchaseControls";
import { VerifiedReviews } from "@/features/aftersale/VerifiedReviews";

export default async function ProductPage({
  params,
  searchParams,
}: PageProps<"/products/[id]">) {
  const [{ id }, { from }] = await Promise.all([params, searchParams]);
  if (!isLongId(id)) notFound();
  const catalog =
    typeof from === "string" && from.startsWith("/products?")
      ? from
      : "/products";
  const product = await getProduct(id).catch(() => undefined);
  if (product === null) notFound();

  return (
    <main className="admin-product-detail">
      <Link className="chip" href={catalog}>
        ← Quay lại sản phẩm
      </Link>
      {product === undefined ? (
        <p role="alert" className="error">
          Không tải được sản phẩm. <a href={`/products/${id}`}>Thử lại</a>
        </p>
      ) : (
        <>
          <div className="admin-product-overview">
            <div className="product-detail-heading">
              <span className="eyebrow">{product.category}</span>
              <h1>{product.name}</h1>
              <a className="product-review-link" href="#danh-gia">
                {product.reviewSummary ? (
                  <ProductRating summary={product.reviewSummary} />
                ) : "Xem đánh giá"}
              </a>
            </div>
            <ProductGallery key={product.id} product={product} />
            <div className="product-detail-info">
              <p className="product-detail-price">{money(product.price)}</p>
              <dl className="admin-product-info">
                <div>
                  <dt>SKU</dt>
                  <dd>{product.sku}</dd>
                </div>
                <div>
                  <dt>Tình trạng</dt>
                  <dd>{product.stock > 0 ? "Còn hàng" : "Hết hàng"}</dd>
                </div>
                <div>
                  <dt>Loại da</dt>
                  <dd>{product.skins || "Chưa có"}</dd>
                </div>
              </dl>
              <ProductPurchaseControls id={product.id} stock={product.stock} />
            </div>
          </div>
          <ProductStory product={product} />
          <section className="admin-product-section">
            <h2>Thành phần</h2>
            <p className="admin-product-ingredients">
              {product.ingredients || "Chưa có"}
            </p>
          </section>
          <VerifiedReviews
            key={product.id}
            productId={product.id}
            summary={product.reviewSummary}
          />
        </>
      )}
    </main>
  );
}
