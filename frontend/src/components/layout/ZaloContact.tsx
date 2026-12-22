"use client";

import { zaloSupport } from "@/lib/storefront-contact";
import { useStore } from "@/providers/StoreProvider";

export function ZaloContact() {
  const { ready, user, sessionUnavailable } = useStore();
  if (!ready || sessionUnavailable || !zaloSupport || (user && user.role !== "CUSTOMER")) return null;
  return <a className="moc-zalo" href={zaloSupport} target="_blank" rel="noopener noreferrer"
    aria-label="Liên hệ Mộc qua Zalo" title="Liên hệ Mộc qua Zalo">
    <svg aria-hidden="true" viewBox="0 0 48 48" width="44" height="44">
      <path fill="white" d="M24 5C12 5 3 12.7 3 23c0 5.1 2.4 9.4 6.2 12.6L7 43l10-3.6c2.2.6 4.6.9 7 .9 12 0 21-7.3 21-17.3S36 5 24 5Z"/>
      <text x="24" y="28" fill="#075ed1" fontSize="15" textAnchor="middle" fontWeight="700">Zalo</text>
    </svg>
  </a>;
}
