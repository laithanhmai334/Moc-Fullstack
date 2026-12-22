import type { ReactNode } from "react";
import { AuthGate } from "@/components/layout/AuthGate";
import { WorkspaceMenuProvider } from "@/components/layout/WorkspaceNavigation";

export default function AdminLayout({ children }: { children: ReactNode }) {
  return (
    <AuthGate requiredRole="STAFF">
      <WorkspaceMenuProvider>{children}</WorkspaceMenuProvider>
    </AuthGate>
  );
}
