"use client";

import Link from "next/link";
import { useStore } from "@/providers/StoreProvider";

export function FooterProfileLink() {
  const { user } = useStore();
  if (user && user.role !== "CUSTOMER") return null;

  return <li><Link href="/profile">Hồ sơ chăm sóc da</Link></li>;
}
