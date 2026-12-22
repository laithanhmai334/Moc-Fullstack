import { AdminPanel } from "@/features/admin/AdminPanel";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { resolveAdminTab } from "@/features/admin/admin-navigation";
import { isLongId } from "@/lib/ids";

export default async function AdminPage({ searchParams }: PageProps<"/admin">) {
  const query = await searchParams;
  const tab = resolveAdminTab(query.tab ?? (query.create === "1" ? "products" : undefined));
  const reviewOrderId = typeof query.reviewOrderId === "string" && isLongId(query.reviewOrderId) ? query.reviewOrderId : undefined;
  return (
    <AdminWorkspace section={tab}>
      <AdminPanel productId={typeof query.productId === "string" ? query.productId : undefined} tab={tab} create={query.create === "1"} reviewOrderId={reviewOrderId} />
    </AdminWorkspace>
  );
}
