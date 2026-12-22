"use client";

import ShipperLayout from "@/app/shipper/layout";
import { AuthGate } from "@/components/layout/AuthGate";
import { WorkspaceMenuProvider } from "@/components/layout/WorkspaceNavigation";
import { AdminWorkspace } from "@/features/admin/AdminWorkspace";
import { Faults } from "@/features/faults/Faults";
import { staffDashboardPath } from "@/lib/login-navigation";
import { useStore } from "@/providers/StoreProvider";

export default function Page() {
  const { user } = useStore();
  return (
    <AuthGate redirectGuests>
      {staffDashboardPath(user) === "/admin" ? (
        <WorkspaceMenuProvider>
          <AdminWorkspace section="myFaults">
            <Faults />
          </AdminWorkspace>
        </WorkspaceMenuProvider>
      ) : staffDashboardPath(user) === "/shipper" ? (
        <ShipperLayout><main className="dashboard"><Faults /></main></ShipperLayout>
      ) : (
        <main className="dashboard"><Faults /></main>
      )}
    </AuthGate>
  );
}
