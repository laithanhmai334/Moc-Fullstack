import type { ReactNode } from "react";
import { AuthGate } from "@/components/layout/AuthGate";
import { WorkspaceMenuProvider } from "@/components/layout/WorkspaceNavigation";
import styles from "@/components/layout/workspace.module.css";
import { ShipperNavigation } from "@/features/delivery/ShipperNavigation";

export default function ShipperLayout({ children }: { children: ReactNode }) {
  return (
    <AuthGate requiredRole="SHIPPER">
      <WorkspaceMenuProvider>
        <div className={styles.workspace}>
          <ShipperNavigation />
          <div className={styles.content}>{children}</div>
        </div>
      </WorkspaceMenuProvider>
    </AuthGate>
  );
}
