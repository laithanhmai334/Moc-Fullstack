import { OrderList } from "@/features/orders/OrderList";
import { AdminExchanges } from "@/features/aftersale/AdminExchanges";
import { AdminProducts } from "./AdminProducts";
import { StockReceipts } from "./StockReceipts";
import { Operations } from "./Operations";
import { CatalogSettings } from "./CatalogSettings";
import { AdminCustomers, AdminReviews } from "./AdminManagement";
import { AdminReportPanel } from "./AdminReportPanel";
import { AdminAdvertisements } from "./AdminAdvertisements";
import type { AdminTab } from "./admin-navigation";

export function AdminPanel({
  tab,
  create,
  productId,
  reviewOrderId,
}: {
  tab: AdminTab;
  create: boolean;
  productId?: string;
  reviewOrderId?: string;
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
      {tab === "stock" && <StockReceipts key={productId} productId={productId} />}
      {(tab === "purchases" || tab === "inventory" || tab === "finance" || tab === "promotions") && <Operations key={tab + (productId ?? "")} tab={tab} productId={productId} />}
      {tab === "exchanges" && <AdminExchanges />}
      {tab === "customers" && <AdminCustomers />}
      {tab === "reviews" && <AdminReviews key={reviewOrderId} orderId={reviewOrderId} />}
      {tab === "reports" && <AdminReportPanel />}
      {tab === "options" && <CatalogSettings />}
    </>
  );
}
