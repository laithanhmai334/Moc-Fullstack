import { OrderList } from "@/features/orders/OrderList";
import { AdminExchanges } from "@/features/aftersale/AdminExchanges";
import { AdminProducts } from "./AdminProducts";
import { StockReceipts } from "./StockReceipts";
import { CatalogSettings } from "./CatalogSettings";
import { AdminCustomers, AdminReviews } from "./AdminManagement";
import { AdminReportPanel } from "./AdminReportPanel";
import { AdminAdvertisements } from "./AdminAdvertisements";
import type { AdminTab } from "./admin-navigation";

export function AdminPanel({
  tab,
  create,
}: {
  tab: AdminTab;
  create: boolean;
}) {
  return (
    <>
      <header className="dashboard-heading">
        <h1>Quản trị cửa hàng</h1>
      </header>
      {tab === "products" && (
        <AdminProducts key={String(create)} create={create} />
      )}
      {tab === "orders" && <OrderList admin />}
      {tab === "advertisements" && <AdminAdvertisements />}
      {tab === "stock" && <StockReceipts />}
      {tab === "exchanges" && <AdminExchanges />}
      {tab === "customers" && <AdminCustomers />}
      {tab === "reviews" && <AdminReviews />}
      {tab === "reports" && <AdminReportPanel />}
      {tab === "options" && <CatalogSettings />}
    </>
  );
}
