import type { PayrollBank } from "@/types";

export async function GET() {
  try {
    const response = await fetch("https://api.vietqr.io/v3/banks", {
      next: { revalidate: 86400 },
      signal: AbortSignal.timeout(5000),
    });
    if (!response.ok) throw new Error("VietQR request failed");

    const result: { code?: string; data?: Partial<PayrollBank>[] } = await response.json();
    if (result.code !== "00" || !Array.isArray(result.data)) throw new Error("Invalid VietQR response");

    const banks: PayrollBank[] = [];
    for (const bank of result.data) {
      if (typeof bank?.code !== "string" || typeof bank.shortName !== "string" || typeof bank.name !== "string") continue;
      const { code, shortName, name } = bank;
      if (code && shortName.trim() && shortName.length <= 100 && name.trim()) {
        banks.push({ code, shortName, name });
      }
    }
    if (!banks.length) throw new Error("Empty VietQR bank list");
    return Response.json(banks);
  } catch {
    return Response.json({ message: "Chưa tải được danh sách ngân hàng. Vui lòng thử lại." }, { status: 503 });
  }
}
