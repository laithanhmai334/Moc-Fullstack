import type { CodHandoverStatus, Order } from "@/types";

export const orderActionLabels = {
  STORE_PROCESSING: "Chờ cửa hàng xử lý",
  REPLACEMENT_ASSIGNMENT: "Chờ phân công giao thay thế",
  REASSIGNMENT: "Chờ phân công giao lại do thất bại",
  PICKUP_ASSIGNMENT: "Chờ phân công lấy hàng cần đổi",
  COD_TRANSFERRING: "Đã giao – Đang chuyển tiền COD",
  COD_AWAITING_RECONCILIATION: "Đã giao – Đang đợi đối soát COD",
  STOCK_RETURN: "Chờ nhận kiện hoàn về kho",
  DISPUTE_REVIEW: "Chờ đối chiếu thanh toán lỗi",
} as const;

export function codOrderLabel(status?: CodHandoverStatus | null) {
  if (status === "SUBMITTED") return orderActionLabels.COD_AWAITING_RECONCILIATION;
  if (status === "PENDING" || status === "DISCREPANCY") return orderActionLabels.COD_TRANSFERRING;
}

const STEPS = [
  { value: "PENDING", label: "Chờ xác nhận" },
  { value: "CONFIRMED", label: "Đang phân công shipper" },
  { value: "SHIPPING", label: "Đang vận chuyển" },
  { value: "DELIVERED", label: "Giao thành công" },
];
export function orderStatusLabel(order: Order): string {
  if (order.disputeStatus === "PAYMENT") return orderActionLabels.DISPUTE_REVIEW;
  if (order.disputeStatus === "REFUND") return "Đối chiếu hoàn tiền khách";
  if (order.disputeStatus === "NOT_RECEIVED") return "Đối chiếu khách báo chưa nhận hàng";
  if (order.status === "CANCELLED") {
    if (order.refundStatus === "PENDING") return "Đang hoàn tiền";
    if (order.refundStatus === "REFUNDED") return "Đã hoàn tiền";
    return "Đã hủy";
  }
  if (order.deliveryStatus === "ASSIGNED") return order.status === "SHIPPING" ? "Chờ giao lại" : "Shipper đang lấy hàng";
  if (order.deliveryStatus === "FAILED") return "Đang chờ phân công giao hàng";
  if (order.status === "PENDING" && order.paymentReviewStatus === "NEEDS_REVIEW") return "Cần đối soát thanh toán";
  if (order.status === "PENDING" && order.paymentReviewStatus === "VERIFYING") return "Chờ xác minh thanh toán";
  if (order.status === "PENDING" && order.paymentReviewStatus === "PARTIAL") return "Đã nhận một phần thanh toán";
  if (order.status === "PENDING" && order.payment?.method === "SEPAY" && order.payment.status !== "PAID") return "Chờ thanh toán";
  return STEPS.find(step => step.value === order.status)?.label ?? order.status;
}

export function OrderStatusBadge({ order, admin = false }: { order: Order; admin?: boolean }) {
  const cancelled = order.status === "CANCELLED";
  const codLabel = admin && order.status === "DELIVERED" ? codOrderLabel(order.codHandoverStatus) : undefined;
  return (
    <span className={cancelled ? "badge order-status-badge order-status-cancelled" : "badge order-status-badge"}>
      {cancelled && <span aria-hidden="true">×</span>}
      {codLabel ?? orderStatusLabel(order)}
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
      <span>{index === current ? orderStatusLabel(order) : step.label}</span>
    </li>)}
  </ol>;
}
