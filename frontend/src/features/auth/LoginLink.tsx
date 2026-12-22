"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import type { ReactNode } from "react";
import { currentPage, loginHref } from "@/lib/login-navigation";

export function LoginLink({ children, className, register = false }: {
  children: ReactNode;
  className?: string;
  register?: boolean;
}) {
  const pathname = usePathname();
  const router = useRouter();
  return (
    <Link
      className={className}
      href={loginHref(pathname, register)}
      onNavigate={(event) => {
        event.preventDefault();
        router.push(loginHref(currentPage(), register));
      }}
    >
      {children}
    </Link>
  );
}
