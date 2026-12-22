"use client";

import { useRouter } from "next/navigation";
import { useEffect } from "react";
import { staffDashboardPath } from "@/lib/login-navigation";
import { useStore } from "@/providers/StoreProvider";

export function HomeWorkspaceRedirect() {
  const router = useRouter();
  const { user } = useStore();
  const dashboard = staffDashboardPath(user);

  useEffect(() => {
    if (dashboard) router.replace(dashboard);
  }, [dashboard, router]);

  return null;
}
