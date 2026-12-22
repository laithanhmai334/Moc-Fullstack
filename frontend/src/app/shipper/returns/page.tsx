import { redirect } from "next/navigation";
import { ExchangeTasks } from "@/features/delivery/ExchangeTasks";
import { exchangeHref } from "@/features/delivery/exchange-tasks";
import { isLongId } from "@/lib/ids";
import "@/features/delivery/delivery.css";
import styles from "@/features/delivery/shipper-returns.module.css";

export default async function ShipperReturnsPage({ searchParams }: PageProps<"/shipper/returns">) {
  const { task, exchangeId } = await searchParams;
  if ((task === "pickup" || task === "delivery") && typeof exchangeId === "string" && isLongId(exchangeId))
    redirect(exchangeHref(exchangeId, task));
  return (
    <main className={`delivery-page shipper-workspace-page ${styles.page}`}>
      <header className={styles.hero}>
        <h1>Đơn hoàn hàng</h1>
      </header>
      <ExchangeTasks kind="delivery" />
      <ExchangeTasks kind="pickup" />
    </main>
  );
}
