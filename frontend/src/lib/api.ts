let csrf: string | undefined;
let csrfRequest: Promise<string> | undefined;

function browserApiHeaders(): Record<string, string> {
  if (typeof window !== "undefined" && window.location.hostname.endsWith(".ngrok-free.dev")) {
    return { "ngrok-skip-browser-warning": "1" };
  }
  return {};
}

export function resetCsrfToken() {
  csrf = undefined;
}

async function loadCsrf(): Promise<string> {
  const response = await fetch("/api/auth/csrf", {
    credentials: "same-origin",
    cache: "no-store",
    headers: browserApiHeaders(),
  });
  if (!response.ok) throw new ApiError(response.status, "Không kết nối được máy chủ");
  const data: { token: string } = await response.json();
  return data.token;
}
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}
async function apiResponse(
  path: string,
  options: RequestInit = {},
): Promise<Response> {
  const method = options.method || "GET";
  if (!["GET", "HEAD", "OPTIONS"].includes(method) && !csrf) {
    csrfRequest ??= loadCsrf().finally(() => { csrfRequest = undefined; });
    csrf = await csrfRequest;
  }
  const response = await fetch(`/api${path}`, {
    ...options,
    credentials: "same-origin",
    cache: "no-store",
    headers: {
      ...browserApiHeaders(),
      ...(options.body && !(options.body instanceof FormData) ? { "Content-Type": "application/json" } : {}),
      ...(csrf ? { "X-XSRF-TOKEN": csrf } : {}),
      ...options.headers,
    },
  });
  if (!response.ok) {
    const data = await response
      .json()
      .catch(() => ({ message: "Không kết nối được API. Kiểm tra backend." }));
    if (response.status === 403) csrf = undefined;
    throw new ApiError(
      response.status,
      data.message || "Yêu cầu không thành công",
    );
  }
  return response;
}

export async function api<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await apiResponse(path, options);
  return response.status === 204 ? (undefined as T) : response.json();
}

export async function apiPdf(path: string): Promise<Blob> {
  const response = await apiResponse(path, {
    headers: { Accept: "application/pdf" },
    signal: AbortSignal.timeout(15000),
  });
  if (response.headers.get("content-type")?.split(";")[0].trim().toLowerCase() !== "application/pdf") {
    throw new Error("Máy chủ chưa trả về tệp PDF. Vui lòng thử lại.");
  }
  return response.blob();
}
export const json = (method: string, body: unknown): RequestInit => ({
  method,
  body: JSON.stringify(body),
});
const currency = new Intl.NumberFormat("vi-VN", { style: "currency", currency: "VND" });
export const money = (amount: number) => currency.format(amount);
export const message = (error: unknown) =>
  error instanceof Error ? error.message : "Có lỗi xảy ra";
export const statusLabel: Record<string, string> = {
  PENDING: "Chờ xác nhận",
  CONFIRMED: "Đã xác nhận",
  SHIPPING: "Đang giao",
  DELIVERED: "Đã giao",
  CANCELLED: "Đã hủy",
};
