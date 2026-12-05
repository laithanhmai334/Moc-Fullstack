import type { ReactNode } from "react";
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
    <div className={styles.workspace}>
      <AdminNavigation section={section} detail={detail} />
      <main className={`dashboard ${styles.content}`}>{children}</main>
    </div>
  );
}
