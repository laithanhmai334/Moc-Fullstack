const base = (process.env.NEXT_PUBLIC_DELIVERY_API_BASE || "/api").replace(/\/$/, "");

export async function deliveryRequest<T>(path: string, options: RequestInit = {}): Promise<T> {
  const response = await send(path, options);
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

async function send(path: string, options: RequestInit = {}): Promise<Response> {
  const headers = new Headers(options.headers);
  const method = (options.method || "GET").toUpperCase();
  if (!["GET", "HEAD", "OPTIONS"].includes(method)) {
    const csrf = await deliveryRequest<{ token: string }>("/auth/csrf");
    headers.set("X-XSRF-TOKEN", csrf.token);
  }
  const response = await fetch(`${base}${path}`, {
    ...options, headers, credentials: "include", cache: "no-store",
  });
  if (!response.ok) {
    const body = await response.json().catch(() => null);
    throw new Error(body?.message || `Không thể xử lý yêu cầu (${response.status})`);
  }
  return response;
}

export function deliveryJson(method: string, value: unknown): RequestInit {
  return { method, headers: { "Content-Type": "application/json" }, body: JSON.stringify(value) };
}

export async function deliveryPhoto(orderId: number): Promise<Blob> {
  const response = await send(`/orders/${orderId}/delivery/photo`);
  return response.blob();
}
