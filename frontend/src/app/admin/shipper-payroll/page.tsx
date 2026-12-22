import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { ShipperPayrollPage } from "@/features/delivery/ShipperPayrollPage";
import { AuthGate } from "@/components/layout/AuthGate";

export default function Page() {
  return (
    <AdminWorkspace section="shipperPayroll">
      <AuthGate requiredRole="ADMIN"><ShipperPayrollPage admin /></AuthGate>
    </AdminWorkspace>
  );
}
