import { AdminDeliveryPage } from "@/features/delivery/AdminDeliveryPage";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";

export default function Page() {
  return (
    <AdminWorkspace section="deliveries">
      <AdminDeliveryPage />
    </AdminWorkspace>
  );
}
