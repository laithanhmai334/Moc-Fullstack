import { AdminPanel } from "@/features/admin/AdminPanel";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { resolveAdminTab } from "@/features/admin/admin-navigation";

export default async function AdminPage({ searchParams }: PageProps<"/admin">) {
  const query = await searchParams;
  const tab = resolveAdminTab(query.tab);
  return (
    <AdminWorkspace section={tab}>
      <AdminPanel tab={tab} create={query.create === "1"} />
    </AdminWorkspace>
  );
}
