import type { CodHandoverStatus, DeliveryFailureKind, Order } from "@/types";

export type Delivery = import("@/types").ParcelCustody & {
  orderId: number;
  etaFrom?: string | null;
  promisedDate?: string | null;
  revisedEta?: string | null;
  redeliveryDate?: string | null;
  failureKind?: DeliveryFailureKind | null;
  items?: Order["items"];
  orderStatus: string;
  recipient: string;
  phone: string;
  address: string;
  total: number;
  paymentMethod: string;
  paymentStatus: string;
  shipperId: number | null;
  shipperName: string | null;
  status: string | null;
  assignedAt: string | null;
  startedAt: string | null;
  completedAt: string | null;
  failureReason: string | null;
  note: string | null;
  codCollected: number;
  codHandoverStatus?: CodHandoverStatus | null;
  hasPhoto: boolean;
  events: { action: string; note: string; createdAt: string }[];
};
export type DeliveryUser = { id: number; name: string; email: string; role: string };
export const labels: Record<string, string> = {
  ASSIGNED: "Chờ shipper nhận hàng", OUT_FOR_DELIVERY: "Đang giao hàng",
  FAILED: "Đang chờ phân công giao hàng", DELIVERED: "Đã giao hàng",
  SHIPPER_PICKUP_UNABLE: "Shipper không lấy được hàng",
  SHIPPER_UNABLE: "Shipper chưa giao được",
  SHIPPER_ACCIDENT: "Shipper gặp tai nạn",
  SHIPPER_REASSIGNED: "Đã đổi shipper",
  CUSTOMER_RESCHEDULED: "Khách hẹn giao lại",
  CUSTOMER_UNREACHABLE: "Không liên hệ được khách",
  CUSTOMER_REFUSED: "Khách từ chối nhận hàng",
};
export const formatMoney = (value: number) => new Intl.NumberFormat("vi-VN", {
  style: "currency", currency: "VND",
}).format(value);
export const formatTime = (value: string) => new Date(value).toLocaleString("vi-VN");
export const formatDeliveryDate = (value: string) => value.split("-").reverse().join("/");
export const vietnamToday = () => new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Asia/Ho_Chi_Minh", year: "numeric", month: "2-digit", day: "2-digit",
}).format(new Date());
