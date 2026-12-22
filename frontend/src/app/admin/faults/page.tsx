import { AuthGate } from "@/components/layout/AuthGate";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { Faults } from "@/features/faults/Faults";

export default async function Page({ searchParams }: { searchParams: Promise<{ view?: string }> }) {
  const { view } = await searchParams;
  return <AdminWorkspace section="faults">
    <AuthGate requiredRole="ADMIN">
      <header className="dashboard-heading"><h1>Quản lý lỗi</h1></header>
      <Faults admin key={view} initialView={view === "appeals" ? "appeals" : "pending"} />
    </AuthGate>
  </AdminWorkspace>;
}
