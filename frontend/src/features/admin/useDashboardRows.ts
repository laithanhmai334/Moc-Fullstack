"use client";

import { useEffect, useState } from "react";
import { api, message } from "@/lib/api";

export const dashboardPageSize = 25;

export function useDashboardRows<T>(path: string, page: number) {
  const [response, setResponse] = useState<{ path: string; rows?: T[]; error?: string }>();
  const [revision, setRevision] = useState(0);
  const url = path + (path.includes("?") ? "&" : "?") + "page=" + page;

  useEffect(() => {
    const request = new AbortController();
    setResponse(undefined);
    void api<T[]>(url, { signal: request.signal }).then(rows => {
      if (!request.signal.aborted) setResponse({ path: url, rows });
    }).catch(error => {
      if (!request.signal.aborted) setResponse({ path: url, error: message(error) });
    });
    return () => request.abort();
  }, [url, revision]);

  const current = response?.path === url ? response : undefined;
  return {
    revision,
    rows: current?.rows?.slice(0, dashboardPageSize),
    more: (current?.rows?.length ?? 0) > dashboardPageSize,
    loading: !current,
    error: current?.error,
    refresh: () => setRevision(value => value + 1),
  };
}
