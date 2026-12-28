import { randomUUID } from "node:crypto";
import type { APIRequestContext, APIResponse } from "@playwright/test";

export type Account = { id: number; role: "CUSTOMER" | "ADMIN" | "SHIPPER" };
export type Credentials = { email: string; password: string };
export type Order = {
  id: number;
  total: number;
  status: string;
  payment: { method: string; status: string };
  cancellationReason?: string;
};
export type Option = { id: number; name: string };
export type Product = {
  id: number;
  sku: string;
  name: string;
  price: number;
  stock: number;
};

export const shipping = {
  recipient: "Khách kiểm thử Mộc",
  phone: "0900000000",
  address: "Địa chỉ kiểm thử Mộc, Quận 1",
  deliveryZone: "HCM",
};

export function syntheticAccount() {
  return {
    email: `e2e-${randomUUID()}@example.test`,
    password: `E2E-${randomUUID()}`,
    name: "Tài khoản kiểm thử Mộc",
  };
}

export function vietnamDate(days = 0) {
  return new Intl.DateTimeFormat("sv-SE", {
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(Date.now() + days * 86400000);
}

type FetchOptions = NonNullable<Parameters<APIRequestContext["fetch"]>[1]>;

export async function approveShipper(api: MocApi, admin: MocApi, id: number) {
  const day = vietnamDate();
  const start = 7 + (8 - new Date(day).getUTCDay()) % 7;
  const dates = Array.from({ length: 7 }, (_, i) => new Date(Date.parse(day) + (start+i)*86400000).toISOString().slice(0,10));
  const { revision } = await api.json<{ revision: number }>("/staff/me", {
    method: "PUT",
    data: {
      details: { birthDate: "1999-01-01", citizenId: String(id).padStart(12,"0"), taxCode: String(id).padStart(10,"0"),
        bankName: "Test", bankAccount: "00001", accountHolder: "Test", position: "Giao hàng" },
      shift: { dates, starts: "00:00", ends: "23:59" },
    },
  });
  await admin.send(`/admin/staff/${id}/review`, { method: "POST", data: { revision, approve: true } });
  // Weekly registration starts at least 7 days ahead. Cover deliveries due this week.
  await admin.send(`/admin/staff/${id}/shifts`, {
    method: "POST",
    data: { dates: [1, 2, 3].map((days) => vietnamDate(days)), starts: "00:00", ends: "23:59", reason: "Ca kiểm thử" },
  });
}

export class MocApi {
  constructor(private readonly request: APIRequestContext) {}

  async send(
    path: string,
    options: FetchOptions = {},
    expected = 200,
  ): Promise<APIResponse> {
    const method = options.method ?? "GET";
    const headers = { ...options.headers };
    if (method !== "GET") {
      const csrf = await this.send("/auth/csrf");
      const { token } = (await csrf.json()) as { token: string };
      headers["X-XSRF-TOKEN"] = token;
    }
    const endpoint = `${method} /api${path.split("?")[0]}`;
    const response = await this.request
      .fetch(`/api${path}`, { ...options, method, headers, maxRedirects: 0 })
      .catch(() => {
        throw new Error(
          `Không gửi được ${endpoint}. Kiểm tra máy chủ E2E và proxy /api.`,
        );
      });
    if (response.status() !== expected) {
      throw new Error(
        `${endpoint} trả về ${response.status()}, kỳ vọng ${expected}`,
      );
    }
    return response;
  }

  async json<T>(
    path: string,
    options?: FetchOptions,
    expected?: number,
  ): Promise<T> {
    const response = await this.send(path, options, expected);
    return (await response.json()) as T;
  }

  async login(credentials: Credentials) {
    await this.send("/auth/login", { method: "POST", data: credentials });
    return this.json<Account>("/auth/me");
  }

  async register(credentials = syntheticAccount()) {
    await this.send(
      "/auth/register",
      { method: "POST", data: credentials },
      201,
    );
    return this.json<Account>("/auth/me");
  }
}
