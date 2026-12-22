export const exchangeTasks = {
  pickup: {
    route: "exchange-pickups", title: "Lấy hàng trả", tracking: "MV-TR",
    action: "Xác nhận đã lấy hàng", done: "Đã lấy hàng trả", empty: "Chưa có kiện hàng trả cần lấy.",
    photo: "Ảnh kiện hàng khi lấy", pending: "Chờ lấy hàng", schedule: "Lấy hàng từ ngày",
  },
  delivery: {
    route: "exchange-deliveries", title: "Giao hàng thay thế", tracking: "MV-TH",
    action: "Xác nhận đã giao hàng", done: "Đã giao hàng thay thế", empty: "Chưa có kiện hàng thay thế cần giao.",
    photo: "Ảnh kiện hàng khi giao", pending: "Chờ giao hàng", schedule: "Dự kiến giao",
  },
} as const;

export type ExchangeTask = keyof typeof exchangeTasks;

export function exchangeHref(id: number | string, task?: ExchangeTask) {
  return `/shipper/returns/${id}${task ? `?task=${task}` : ""}`;
}
