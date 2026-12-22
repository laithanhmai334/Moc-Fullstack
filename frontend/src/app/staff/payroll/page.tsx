import { AuthGate } from "@/components/layout/AuthGate";
import { WorkspaceMenuProvider } from "@/components/layout/WorkspaceNavigation";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { ShipperPayrollPage } from "@/features/delivery/ShipperPayrollPage";

export default async function Page({ searchParams }: PageProps<"/staff/payroll">) {
  const { month } = await searchParams;
  const period = typeof month === "string" ? month : undefined;
  return (
    <AuthGate requiredRole="EMPLOYEE" redirectGuests>
      <WorkspaceMenuProvider>
        <AdminWorkspace section="myPayroll">
          <ShipperPayrollPage key={period} initialMonth={period} employee />
        </AdminWorkspace>
      </WorkspaceMenuProvider>
    </AuthGate>
  );
}
