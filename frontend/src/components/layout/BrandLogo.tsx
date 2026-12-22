import Link from "next/link";
import styles from "./brand-logo.module.css";

export function BrandLogo({ large = false }: { large?: boolean }) {
  return (
    <Link
      className={`${styles.logo}${large ? ` ${styles.large}` : ""}`}
      href="/"
      aria-label="Mộc Skin & Soul – Trang chủ"
    >
      <span className={styles.name}>mộc</span>
      <span className={styles.signature}>SKIN &amp; SOUL</span>
    </Link>
  );
}
