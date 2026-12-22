import { AuthGate } from "@/components/layout/AuthGate";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { StaffReview } from "@/features/staff/StaffReview";

export default function Page() {
  return <AdminWorkspace section="staff">
    <AuthGate requiredRole="ADMIN"><StaffReview /></AuthGate>
  </AdminWorkspace>;
}
