import type { ReactNode } from "react";
import workspace from "@/components/layout/workspace.module.css";
import { AdminNavigation } from "./AdminNavigation";
import type { AdminSection } from "./admin-navigation";
import styles from "./admin-workspace.module.css";

export function AdminWorkspace({
  section,
  detail,
  children,
}: {
  section: AdminSection;
  detail?: boolean;
  children: ReactNode;
}) {
  return (
    <div className={workspace.workspace}>
      <AdminNavigation section={section} detail={detail} />
      <main className={`dashboard ${workspace.content} ${styles.content}`}>{children}</main>
    </div>
  );
}
