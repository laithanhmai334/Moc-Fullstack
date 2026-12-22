"use client";

import Link from "next/link";
import { useEffect, useRef } from "react";
import { WorkspaceNavigation } from "@/components/layout/WorkspaceNavigation";
import styles from "@/components/layout/workspace.module.css";
import { useStore } from "@/providers/StoreProvider";
import {
  adminGroups,
  adminSections,
  type AdminSection,
} from "./admin-navigation";

export function AdminNavigation({
  section,
  detail = false,
}: {
  section: AdminSection;
  detail?: boolean;
}) {
  const activeGroup = useRef<HTMLDetailsElement>(null);
  const { user } = useStore();

  useEffect(() => {
    if (activeGroup.current) activeGroup.current.open = true;
  }, [section]);

  function sectionLink(key: AdminSection, onNavigate: () => void) {
    const { label, href } = adminSections[key];
    return (
      <Link
        className={styles.link}
        href={href}
        aria-current={
          key === section ? (detail ? "location" : "page") : undefined
        }
        onNavigate={onNavigate}
      >
        {label}
      </Link>
    );
  }

  return (
    <WorkspaceNavigation label="Các mục quản trị" menuLabel="menu quản trị">
      {(onNavigate) => (
        <>
          <li>{sectionLink("reports", onNavigate)}</li>
          {user?.role === "ADMIN" && <li>{sectionLink("finance", onNavigate)}</li>}
          <li>{sectionLink("myFaults", onNavigate)}</li>
          {user?.role === "EMPLOYEE" && <li>{sectionLink("myPayroll", onNavigate)}</li>}
          {adminGroups.map((group) => {
            const active = group.sections.includes(section);
            return (
              <li key={group.label}>
                <details
                  ref={active ? activeGroup : undefined}
                  open={active}
                  data-current={active}
                  className={styles.group}
                >
                  <summary>{group.label}</summary>
                  <ul className={styles.children}>
                    {group.sections.filter(key => user?.role === "ADMIN" || !["shipperPayroll", "employees", "faults", "staff", "purchases", "promotions"].includes(key)).map((key) => (
                      <li key={key}>{sectionLink(key, onNavigate)}</li>
                    ))}
                  </ul>
                </details>
              </li>
            );
          })}
        </>
      )}
    </WorkspaceNavigation>
  );
}
