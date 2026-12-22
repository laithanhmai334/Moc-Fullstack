import { randomUUID } from "node:crypto";
import { MocApi, shipping, type Order } from "./api";

export async function checkout(
  api: MocApi,
  productId: number,
  settings: {
    guest?: boolean;
    method?: "COD" | "SEPAY";
    quantity?: number;
  } = {},
) {
  const items = [{ productId, quantity: settings.quantity ?? 1 }];
  const paymentMethod = settings.method ?? "COD";
  const quote = await api.json<{ total: number }>("/orders/quote", {
    method: "POST",
    data: { items, paymentMethod, deliveryZone: shipping.deliveryZone },
  });
  const path = settings.guest ? "/guest/orders" : "/orders";
  const options = {
    method: "POST",
    headers: settings.guest ? { "X-Guest-Checkout": randomUUID() } : undefined,
    data: {
      ...shipping,
      items,
      paymentMethod,
      expectedTotal: quote.total,
      requestKey: randomUUID(),
    },
  };
  return {
    order: await api.json<Order>(path, options, 201),
    retry: () => api.json<Order>(path, options, 201),
    path,
  };
}

export async function orderStatus(admin: MocApi, id: number, status: string) {
  return admin.json<Order>(`/admin/orders/${id}`, {
    method: "PATCH",
    data: { status },
  });
}

export async function assign(
  admin: MocApi,
  orderId: number,
  shipperId: number,
) {
  await admin.send(`/admin/orders/${orderId}/delivery`, {
    method: "PUT",
    data: { shipperId },
  });
}

export async function confirmAndAssign(
  admin: MocApi,
  id: number,
  shipperId: number,
) {
  await orderStatus(admin, id, "CONFIRMED");
  await assign(admin, id, shipperId);
}

export const proofPhoto = {
  name: "synthetic.png",
  mimeType: "image/png",
  buffer: Buffer.from(
    "iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAEUlEQVR4nGPgcotiEJFjgFAADKIBuWpwowIAAAAASUVORK5CYII=",
    "base64",
  ),
};

export function deliveryProof(amount: number, requestKey = randomUUID()) {
  return { requestKey, codCollected: String(amount), photo: proofPhoto };
}

export async function completeViaAdmin(admin: MocApi, id: number) {
  for (const status of ["CONFIRMED", "SHIPPING", "DELIVERED"])
    await orderStatus(admin, id, status);
}
