import type { Order } from "@/types";

const STEPS = [
  { value: "PENDING", label: "Chờ cửa hàng xác nhận" },
  { value: "CONFIRMED", label: "Đã xác nhận" },
  { value: "SHIPPING", label: "Đang giao" },
  { value: "DELIVERED", label: "Đã giao" },
];
export function orderStatusLabel(order: Order): string {
  if (order.status === "CANCELLED") return "Đã hủy";
  if (order.status === "PENDING" && order.payment?.method === "SEPAY" && order.payment.status !== "PAID") return "Chờ thanh toán";
  return STEPS.find(step => step.value === order.status)?.label ?? order.status;
}

export function OrderStatusBadge({ order }: { order: Order }) {
  const cancelled = order.status === "CANCELLED";
  return (
    <span className={cancelled ? "badge order-status-cancelled" : "badge"}>
      {cancelled && <span aria-hidden="true">×</span>}
      {orderStatusLabel(order)}
    </span>
  );
}
export function OrderProgress({ order }: { order: Order }) {
  if (order.status === "CANCELLED") return <p className="order-cancelled" role="status">Đơn hàng đã hủy.</p>;
  const online = order.payment?.method === "SEPAY";
  const paid = order.payment?.status === "PAID";
  const position = STEPS.findIndex(step => step.value === order.status);
  if (position < 0) return null;
  const steps = online ? [{ value: "PAYMENT", label: paid ? "Đã thanh toán" : "Chờ thanh toán" }, ...STEPS] : STEPS;
  const current = online ? (paid ? position + 1 : 0) : position;
  return <ol className="order-progress order-progress-receipt" aria-label="Tiến trình đơn hàng">
    {steps.map((step, index) => <li key={step.value}
      className={index < current ? "is-done" : index === current ? "is-current" : ""}
      aria-current={index === current ? "step" : undefined}>
      <span className="order-progress-dot" aria-hidden="true">{index < current ? "✓" : index + 1}</span>
      <span>{step.label}</span>
    </li>)}
  </ol>;
}
