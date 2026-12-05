"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import {
  adminGroups,
  adminSections,
  type AdminSection,
} from "./admin-navigation";
import styles from "./admin-workspace.module.css";

export function AdminNavigation({
  section,
  detail = false,
}: {
  section: AdminSection;
  detail?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const toggle = useRef<HTMLButtonElement>(null);
  const activeGroup = useRef<HTMLDetailsElement>(null);
  const navId = useId();

  useEffect(() => {
    if (activeGroup.current) activeGroup.current.open = true;
  }, [section]);

  function closeMobileMenu() {
    if (open) {
      setOpen(false);
      toggle.current?.focus();
    }
  }

  function sectionLink(key: AdminSection) {
    const { label, href } = adminSections[key];
    return (
      <Link
        className={styles.link}
        href={href}
        aria-current={
          key === section ? (detail ? "location" : "page") : undefined
        }
        onNavigate={closeMobileMenu}
      >
        {label}
      </Link>
    );
  }

  return (
    <div
      className={styles.sidebar}
      onKeyDown={(event) => {
        if (
          event.key === "Escape" &&
          open &&
          toggle.current?.getClientRects().length
        ) {
          event.preventDefault();
          closeMobileMenu();
        }
      }}
    >
      <button
        className={styles.menuToggle}
        type="button"
        ref={toggle}
        aria-expanded={open}
        aria-controls={navId}
        onClick={() => setOpen(!open)}
      >
        <svg
          viewBox="0 0 24 24"
          width="18"
          height="18"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.75"
          strokeLinecap="round"
          aria-hidden="true"
        >
          <path d="M4 6h16M4 12h16M4 18h16" />
        </svg>
        Menu quản trị
      </button>
      <nav
        id={navId}
        className={styles.navigation}
        data-open={open}
        aria-label="Các mục quản trị"
      >
        <ul className={styles.groups}>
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
                    {group.sections.map((key) => (
                      <li key={key}>{sectionLink(key)}</li>
                    ))}
                  </ul>
                </details>
              </li>
            );
          })}
          <li>{sectionLink("reports")}</li>
        </ul>
      </nav>
    </div>
  );
}
