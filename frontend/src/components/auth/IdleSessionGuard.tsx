"use client";
import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { ApiError, api, json } from "@/lib/api";
export type SessionStatus = {
  sessionRef: string;
  serverTime: string;
  lastActivityAt: string;
  idleExpiresAt: string;
  absoluteExpiresAt: string;
};
export function remainingSessionMs(status: SessionStatus) {
  return Math.max(
    0,
    Math.min(
      Date.parse(status.idleExpiresAt),
      Date.parse(status.absoluteExpiresAt),
    ) - Date.parse(status.serverTime),
  );
}
const SIGNAL = "moc-session-event-v1";
const ACTIVITY_INTERVAL = 15000;
export function IdleSessionGuard({
  userId,
  onExpired,
}: {
  userId: number | null;
  onExpired: () => void;
}) {
  const router = useRouter();
  const expiredCallback = useRef(onExpired);
  expiredCallback.current = onExpired;
  const [connectionError, setConnectionError] = useState(false);
  useEffect(() => {
    if (userId === null) {
      setConnectionError(false);
      return;
    }
    let disposed = false,
      ended = false,
      working = false,
      pendingActivity = false;
    let sessionRef = "",
      deadline = 0,
      nextActivityAt = 0;
    let trailing: ReturnType<typeof setTimeout> | undefined;
    let expiry: ReturnType<typeof setTimeout> | undefined;
    function signal(kind: string) {
      try {
        localStorage.setItem(
          SIGNAL,
          JSON.stringify({
            kind,
            sessionRef,
            nonce: Date.now() + Math.random(),
          }),
        );
      } catch {
        /* Private mode can disable storage; server polling still synchronizes. */
      }
    }
    function expire() {
      if (disposed || ended) return;
      ended = true;
      clearTimeout(trailing);
      clearTimeout(expiry);
      signal("expired");
      expiredCallback.current();
      router.replace("/login?reason=idle");
      router.refresh();
    }
    async function check(activity = false) {
      if (disposed || ended) return;
      if (working) {
        if (activity) pendingActivity = true;
        return;
      }
      working = true;
      const started = performance.now();
      try {
        const status = await api<SessionStatus>(
          activity ? "/auth/activity" : "/auth/session-status",
          activity ? json("POST", {}) : {},
        );
        if (disposed || ended) return;
        sessionRef = status.sessionRef;
        const remaining = remainingSessionMs(status);
        deadline =
          Date.now() + Math.max(0, remaining - (performance.now() - started));
        setConnectionError(false);
        clearTimeout(expiry);
        // Recheck with the server: another tab may have extended the same session.
        expiry = setTimeout(
          () => {
            void check(false);
          },
          Math.max(100, deadline - Date.now() + 100),
        );
        if (activity) signal("activity");
      } catch (err) {
        if (disposed || ended) return;
        if (err instanceof ApiError && err.status === 401) {
          expire();
          return;
        }
        setConnectionError(true);
        // Fail closed at the last server-confirmed deadline when offline.
        if (deadline && Date.now() >= deadline) expire();
      } finally {
        working = false;
        if (pendingActivity && !disposed && !ended) {
          pendingActivity = false;
          void check(true);
        }
      }
    }
    function sendActivity() {
      trailing = undefined;
      if (disposed || ended || document.visibilityState !== "visible") return;
      nextActivityAt = Date.now() + ACTIVITY_INTERVAL;
      void check(true);
    }
    function interaction(event: Event) {
      if (
        !event.isTrusted ||
        disposed ||
        ended ||
        document.visibilityState !== "visible"
      )
        return;
      if (Date.now() >= nextActivityAt) {
        clearTimeout(trailing);
        sendActivity();
      } else if (!trailing)
        trailing = setTimeout(sendActivity, nextActivityAt - Date.now());
    }
    function resumed() {
      if (document.visibilityState === "visible") void check(false);
    }
    function storage(event: StorageEvent) {
      if (event.key !== SIGNAL || !event.newValue) return;
      try {
        const value = JSON.parse(event.newValue);
        if (!sessionRef || value.sessionRef === sessionRef) void check(false);
      } catch {}
    }
    // Opening a page/focusing a tab only reads status; it does not count as activity.
    void check(false);
    const poll = setInterval(() => {
      if (document.visibilityState === "visible") void check(false);
    }, 30000);
    const events = [
      "pointerdown",
      "pointermove",
      "keydown",
      "wheel",
      "touchstart",
      "touchmove",
    ];
    events.forEach((name) =>
      window.addEventListener(name, interaction, {
        passive: true,
        capture: true,
      }),
    );
    window.addEventListener("storage", storage);
    window.addEventListener("focus", resumed);
    document.addEventListener("visibilitychange", resumed);
    return () => {
      disposed = true;
      clearInterval(poll);
      clearTimeout(trailing);
      clearTimeout(expiry);
      events.forEach((name) =>
        window.removeEventListener(name, interaction, true),
      );
      window.removeEventListener("storage", storage);
      window.removeEventListener("focus", resumed);
      document.removeEventListener("visibilitychange", resumed);
    };
  }, [userId, router]);
  return userId !== null && connectionError ? (
    <p className="session-connection-warning" role="status">
      Không kiểm tra được phiên đăng nhập. Kiểm tra kết nối mạng; phiên không
      được gia hạn khi mất kết nối.
    </p>
  ) : null;
}
