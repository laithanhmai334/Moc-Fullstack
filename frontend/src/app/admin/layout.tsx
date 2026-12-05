import type { ReactNode } from "react";
import { AuthGate } from "@/components/layout/AuthGate";

export default function AdminLayout({ children }: { children: ReactNode }) {
  return <AuthGate admin>{children}</AuthGate>;
}
