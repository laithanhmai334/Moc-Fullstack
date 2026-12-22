import Link from "next/link";
import { ProductImage } from "@/components/catalog/ProductImage";
import { CatalogPrice } from "@/components/catalog/CatalogPrice";
import { getAdvertisement } from "@/lib/public-catalog";
import styles from "./home-advertisement.module.css";

const scheduleTime = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short",
  timeStyle: "short",
  timeZone: "Asia/Ho_Chi_Minh",
});

export async function HomeAdvertisement() {
  const ad = await getAdvertisement().catch(() => null);
  if (!ad) return null;

  return (
    <section
      className={styles.advertisement}
      aria-labelledby="home-advertisement-title"
    >
      <div className={styles.image}>
        <ProductImage product={ad} />
      </div>
      <div className={styles.details}>
        <p className={styles.label}>Quảng cáo</p>
        <h2 id="home-advertisement-title">{ad.name}</h2>
        <p className={styles.price}>
          <CatalogPrice price={ad.sellingPrice} listPrice={ad.listPrice} discountPercent={ad.discountPercent} />
        </p>
        <p className={styles.schedule}>
          Hiển thị đến{" "}
          <time dateTime={ad.endsAt}>
            {scheduleTime.format(new Date(ad.endsAt))}
          </time>{" "}
          (giờ Việt Nam)
        </p>
        <Link className="primary" href={`/products/${ad.productId}`}>
          Xem sản phẩm
        </Link>
      </div>
    </section>
  );
}
