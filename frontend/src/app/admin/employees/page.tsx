import { redirect } from "next/navigation";
import { StaffActivity } from "@/features/admin/StaffActivity";
import { AuthGate } from "@/components/layout/AuthGate";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { EmployeeManagement } from "@/features/admin/EmployeeManagement";

export default async function Page({ searchParams }: { searchParams: Promise<{ view?: string }> }) {
  const { view } = await searchParams;
  if (view === "appeals") redirect("/admin/faults?view=appeals");
  return <AdminWorkspace section="employees">
    <AuthGate requiredRole="ADMIN">{view === "activity" ? <StaffActivity /> : <EmployeeManagement />}</AuthGate>
  </AdminWorkspace>;
}
