"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef } from "react";
import { WorkspaceNavigation } from "@/components/layout/WorkspaceNavigation";
import styles from "@/components/layout/workspace.module.css";

const workPages = [
  { href: "/shipper", label: "Đơn giao của tôi" },
  { href: "/shipper/returns", label: "Đơn hoàn hàng" },
  { href: "/faults", label: "Lỗi của tôi" },
];

export function ShipperNavigation() {
  const pathname = usePathname();
  const workGroup = useRef<HTMLDetailsElement>(null);
  const activePage = pathname.startsWith("/shipper/returns/") ? "/shipper/returns"
    : pathname.startsWith("/shipper/deliveries/") ? "/shipper" : pathname;
  const workActive = workPages.some(({ href }) => activePage === href);

  useEffect(() => {
    if (workActive && workGroup.current) workGroup.current.open = true;
  }, [pathname, workActive]);

  return (
    <WorkspaceNavigation label="Các mục shipper" menuLabel="menu shipper">
      {(onNavigate) => (
        <>
          <li>
            <details ref={workGroup} open={workActive} data-current={workActive} className={styles.group}>
              <summary>Công việc của tôi</summary>
              <ul className={styles.children}>
                {workPages.map(({ href, label }) => (
                  <li key={href}>
                    <Link href={href} className={styles.link}
                      aria-current={activePage === href ? "page" : undefined} onNavigate={onNavigate}>
                      {label}
                    </Link>
                  </li>
                ))}
              </ul>
            </details>
          </li>
          <li>
            <Link
              href="/shipper/payroll"
              className={styles.link}
              aria-current={pathname === "/shipper/payroll" ? "page" : undefined}
              onNavigate={onNavigate}
            >
              Lương của tôi
            </Link>
          </li>
        </>
      )}
    </WorkspaceNavigation>
  );
}
