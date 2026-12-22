"use client";

import { createContext, useContext, useId, useRef, useState, useSyncExternalStore, type ReactNode } from "react";
import styles from "./workspace.module.css";

const MenuContext = createContext<{
  open: boolean;
  setOpen: (open: boolean) => void;
} | null>(null);

const desktopMenuQuery = "(width > 960px)";

function subscribeToMenuWidth(onChange: () => void) {
  const media = window.matchMedia(desktopMenuQuery);
  media.addEventListener("change", onChange);
  return () => media.removeEventListener("change", onChange);
}

function isDesktopMenu() {
  return window.matchMedia(desktopMenuQuery).matches;
}

export function WorkspaceMenuProvider({ children }: { children: ReactNode }) {
  const desktop = useSyncExternalStore(subscribeToMenuWidth, isDesktopMenu, () => false);
  const [desktopOpen, setDesktopOpen] = useState(true);
  const [mobileOpen, setMobileOpen] = useState(false);
  const open = desktop ? desktopOpen : mobileOpen;
  const setOpen = desktop ? setDesktopOpen : setMobileOpen;
  return <MenuContext.Provider value={{ open, setOpen }}>{children}</MenuContext.Provider>;
}

export function WorkspaceNavigation({
  label,
  menuLabel,
  children,
}: {
  label: string;
  menuLabel: string;
  children: (onNavigate: () => void) => ReactNode;
}) {
  const menu = useContext(MenuContext);
  const toggle = useRef<HTMLButtonElement>(null);
  const navId = useId();

  if (!menu) throw new Error("WorkspaceNavigation requires WorkspaceMenuProvider");
  const { open, setOpen } = menu;
  const toggleLabel = `${open ? "Ẩn" : "Hiện"} ${menuLabel}`;

  function closeMenu() {
    setOpen(false);
    toggle.current?.focus();
  }

  return (
    <div
      className={styles.sidebar}
      data-open={open}
      onKeyDown={(event) => {
        if (event.key === "Escape" && open) {
          event.preventDefault();
          closeMenu();
        }
      }}
    >
      <button
        className={styles.menuToggle}
        type="button"
        ref={toggle}
        aria-label={toggleLabel}
        aria-expanded={open}
        aria-controls={navId}
        title={toggleLabel}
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
          <rect x="3.5" y="5" width="17" height="14" rx="2" />
          <path d="M9 5v14" />
        </svg>
      </button>
      <nav id={navId} className={styles.navigation} hidden={!open} aria-label={label}>
        <ul className={styles.groups}>
          {children(() => {
            if (!isDesktopMenu()) closeMenu();
          })}
        </ul>
      </nav>
    </div>
  );
}
