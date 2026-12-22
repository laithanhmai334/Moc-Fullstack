"use client";

import styles from "@/features/admin/admin-workspace.module.css";
import { AuthGate } from "@/components/layout/AuthGate";
import { StaffRecord } from "@/features/staff/StaffRecord";
import { useStore } from "@/providers/StoreProvider";

export default function Page() {
  const { user } = useStore();
  return <AuthGate redirectGuests>
    <main className={`dashboard staff-page ${styles.content}`}>
      {user && (user.role === "SHIPPER" || user.role === "EMPLOYEE")
        ? <StaffRecord key={user.id} />
        : <p>Khu vực dành cho nhân viên và shipper.</p>}
    </main>
  </AuthGate>;
}
