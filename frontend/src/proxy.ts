import { NextResponse, type NextRequest } from "next/server";

export function proxy(request: NextRequest) {
  const backend = new URL(process.env.API_INTERNAL_URL || "http://localhost:8080");
  const usesNgrok = /\.ngrok-free\.(app|dev)$/.test(backend.hostname);
  if (!usesNgrok || request.nextUrl.pathname.startsWith("/api/skin-assessment/")) {
    return NextResponse.next();
  }

  const headers = new Headers(request.headers);
  headers.set("ngrok-skip-browser-warning", "true");
  return NextResponse.next({ request: { headers } });
}

export const config = { matcher: "/api/:path*" };
