"use client";

import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { exchangeHref } from "@/features/delivery/exchange-tasks";
import type { NotificationCategory, NotificationInbox, OrderNotification, User } from "@/types";
import styles from "./notification-bell.module.css";

type Role = User["role"] | "GUEST";

const categoryLabels = { ORDER: "Đơn hàng", REVIEW: "Đánh giá", PAYROLL: "Lương" } satisfies Record<NotificationCategory, string>;

const labels: Record<string, string> = {
  PARCEL_PROPOSE_MEETING: "Shipper đã đề xuất điểm hẹn bàn giao",
  PARCEL_CONFIRM_MEETING: "Shipper nhận hàng đã đồng ý điểm hẹn",
  PARCEL_CHANGE_MEETING: "Shipper nhận hàng đề nghị đổi điểm hẹn",
  FAULT_APPEAL: "Có khiếu nại cần xem xét",
  FAULT_REPORT: "Có phiếu xét lỗi cần duyệt",
  FAULT_CONFIRMED: "Đã ghi nhận lỗi. Xem lý do và quyền khiếu nại",
  FAULT_WARNING: "Cảnh cáo · Bạn có từ 3 lỗi trong 30 ngày",
  FAULT_COD: "Tạm khóa COD · Bạn có từ 5 lỗi trong 30 ngày",
  FAULT_REVOKED: "Admin đã thu hồi quyết định ghi lỗi",
  FAULT_UPHELD: "Đã xem xét khiếu nại và giữ nguyên quyết định",
  ORDER_PLACED: "Đã đặt hàng",
  ORDER_CONFIRMED: "Đơn hàng đã được xác nhận",
  ORDER_SHIPPING: "Đơn hàng đang được giao",
  ORDER_DELIVERED: "Đơn hàng đã giao thành công",
  ORDER_CANCELLED: "Đơn hàng đã hủy",
  ORDER_CLAIMED: "Khách đã thêm đơn vào tài khoản",
  DISPUTE_PAYMENT: "Khách báo lỗi chuyển khoản, cần đối chiếu",
  DISPUTE_REFUND: "Khách báo chưa nhận tiền hoàn",
  DISPUTE_NOT_RECEIVED: "Khách báo chưa nhận được hàng",
  REFUND_BANK_SUBMITTED: "Khách đã gửi thông tin tài khoản nhận tiền hoàn",
  PAYMENT_STARTED: "Khách đã bắt đầu thanh toán qua SePay",
  PARCEL_ALERT_1: "Còn 2 giờ đến hạn giao hàng",
  PARCEL_ALERT_2: "Còn dưới 1 giờ đến hạn giao hàng",
  PARCEL_ALERT_3: "Giao quá hạn · Kiểm tra giải trình",
  PARCEL_ALERT_4: "Khẩn cấp · Chưa giải trình, tạm ngưng nhận đơn mới",
  PARCEL_INCOMING: "Có kiện hàng cần tiếp nhận từ shipper khác",
  PARCEL_RETURN: "Admin yêu cầu trả hàng về kho",
  PARCEL_RETURNED: "Shipper đã trả hàng · Chờ kho xác nhận",
  PARCEL_RECEIVE: "Kho đã nhận lại hàng",
  PARCEL_TRANSFER: "Yêu cầu bàn giao trực tiếp",
  PARCEL_RELEASE: "Đã gửi ảnh bàn giao",
  PARCEL_ACCEPT: "Shipper mới đã nhận hàng · Chờ duyệt",
  PARCEL_APPROVE: "Đã duyệt bàn giao · Tiếp tục giao hàng",
  PARCEL_REVOKE: "Đã hủy yêu cầu bàn giao",
  PARCEL_EXTEND: "Đã gia hạn giao hàng",
  PARCEL_EXPLAIN: "Shipper đã gửi giải trình",
  PARCEL_LOST: "Đã ghi nhận thất lạc kiện hàng",
  PARCEL_DAMAGED: "Đã ghi nhận hàng hư hỏng",
  PARCEL_RECOVER: "Kho đã kiểm tra và nhận lại hàng",
  LATE_VOUCHER_CLAIMED: "Khách đã nhận mã giảm giá do giao hàng trễ",
  PAYMENT_REPORTED: "Khách đã báo chuyển khoản",
  PAYMENT_PAID: "Thanh toán đã được xác nhận",
  PAYMENT_EXCEPTION: "Thanh toán cần đối soát",
  DELIVERY_ASSIGNED: "Đơn hàng đã được phân công giao",
  DELIVERY_FAILED: "Giao hàng chưa thành công",
  DELIVERY_UNREACHABLE: "Shipper báo không liên hệ được với khách",
  DELIVERY_REASSIGN: "Chờ phân công lại",
  DELIVERY_RESCHEDULED: "Đã cập nhật lịch giao lại",
  DELIVERY_ETA_CHANGED: "Đã cập nhật ngày giao dự kiến",
  COD_SUBMITTED: "Shipper đã báo bàn giao tiền COD",
  COD_LIMIT_REMINDER: "Đến giờ nhắc bàn giao tiền COD",
  COD_LIMIT_WARNING: "Sắp đến hạn bàn giao tiền COD",
  COD_LIMIT_LATE: "Quá hạn bàn giao · Tạm ngưng nhận đơn COD mới",
  COD_LIMIT_ESCALATED: "Vi phạm thời hạn bàn giao COD cần admin xử lý",
  COD_LIMIT_NEAR_AMOUNT: "Tiền chưa đối soát sắp đạt hạn mức COD",
  COD_LIMIT_AMOUNT: "Đạt hạn mức tiền · Tạm ngưng nhận đơn COD mới",
  COD_LIMIT_REVIEW: "Quá hạn xác nhận tiền COD đã bàn giao",
  COD_LIMIT_DIFFERENCE: "Quá hạn xử lý chênh lệch COD",
  COD_DISCREPANCY: "Tiền COD cần đối soát",
  COD_RECEIVED: "Đã xác nhận nhận đủ tiền COD",
  EXCHANGE_REQUESTED: "Có yêu cầu đổi hàng mới",
  EXCHANGE_APPROVED: "Yêu cầu đổi hàng đã được duyệt",
  EXCHANGE_REJECTED: "Yêu cầu đổi hàng đã bị từ chối",
  EXCHANGE_CANCELLED: "Yêu cầu đổi hàng đã hủy",
  EXCHANGE_PICKUP_ASSIGNED: "Đã cập nhật lịch lấy hàng trả",
  EXCHANGE_PICKED_UP: "Đã lấy hàng trả",
  EXCHANGE_PICKUP_FAILED: "Shipper báo không lấy được hàng trả",
  EXCHANGE_REPLACEMENT_FAILED: "Shipper báo không giao được hàng thay thế",
  EXCHANGE_INSPECTED: "Hàng trả đã được kiểm tra",
  EXCHANGE_REPLACEMENT_PENDING: "Chờ phân công giao thay thế",
  EXCHANGE_REPLACEMENT_ASSIGNED: "Đã phân công giao hàng thay thế",
  EXCHANGE_REPLACEMENT_RESCHEDULED: "Đã cập nhật lịch giao hàng thay thế",
  EXCHANGE_COMPLETED: "Đã giao hàng thay thế",
  REVIEW_SUBMITTED: "Có đánh giá mới",
  REVIEW_PENDING: "Đánh giá mới cần xem xét",
  REVIEW_HIDDEN: "Đánh giá đã được ẩn",
  REVIEW_VISIBLE: "Đánh giá đã được công khai",
};

const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Ho_Chi_Minh",
});

function title(item: OrderNotification, role: Role) {
  if (item.kind === "PAYROLL_PAID") {
    return item.payrollMonth ? `Đã trả lương tháng ${item.payrollMonth.split("-").reverse().join("/")}` : "Đã trả lương";
  }
  if ((role === "ADMIN" || role === "EMPLOYEE") && item.kind === "ORDER_PLACED") return "Có đơn hàng mới";
  if (role === "SHIPPER") {
    if (item.kind === "DELIVERY_ASSIGNED") return "Bạn có đơn giao được phân công";
    if (item.kind === "EXCHANGE_PICKUP_ASSIGNED") return "Bạn có lịch lấy hàng trả";
    if (item.kind === "EXCHANGE_REPLACEMENT_ASSIGNED") return "Bạn có đơn giao hàng thay thế";
  }
  return labels[item.kind] ?? "Có cập nhật về đơn hàng";
}

function destination(item: OrderNotification, role: Role) {
  if (item.category === "PAYROLL") {
    const path = role === "SHIPPER" ? "/shipper/payroll" : "/staff/payroll";
    return item.payrollMonth ? `${path}?month=${encodeURIComponent(item.payrollMonth)}` : path;
  }
  if (item.kind === "FAULT_REPORT" && role === "ADMIN") return "/admin/faults";
  if (item.kind === "FAULT_APPEAL") return "/admin/faults?view=appeals";
  if (item.kind.startsWith("FAULT_") && item.kind !== "FAULT_REPORT") return "/faults";
  if (role === "ADMIN" || role === "EMPLOYEE") return `/admin/orders/${item.orderId}`;
  if (role === "SHIPPER") {
    if (item.exchangeId) {
      const task = item.kind === "EXCHANGE_PICKUP_ASSIGNED" ? "pickup" : "delivery";
      return `${exchangeHref(item.exchangeId)}/order?task=${task}`;
    }
    if (item.kind === "PARCEL_INCOMING") return "/shipper#tiep-nhan";
    return `/shipper/deliveries/${item.orderId}`;
  }
  return `${role === "GUEST" ? "/guest-order" : "/orders"}/${item.orderId}`;
}

export function NotificationBell({ role, guestOrderId }: { role: Role; guestOrderId?: string }) {
  const endpoint = role === "GUEST" ? `/guest/orders${guestOrderId ? "/" + guestOrderId : ""}/notifications` : "/notifications";
  const showCategories = role === "ADMIN" || role === "EMPLOYEE" || role === "SHIPPER";
  const categories: NotificationCategory[] = role === "EMPLOYEE" || role === "SHIPPER"
    ? ["ORDER", "REVIEW", "PAYROLL"] : ["ORDER", "REVIEW"];
  const dialog = useRef<HTMLDialogElement>(null);
  const [open, setOpen] = useState(false);
  const [inbox, setInbox] = useState<NotificationInbox>();
  const [category, setCategory] = useState<NotificationCategory>("ORDER");
  const [history, setHistory] = useState<number[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [readError, setReadError] = useState("");
  const [reading, setReading] = useState<number | "all">();
  const [revision, setRevision] = useState(0);
  const before = history.at(-1);
  const unread = inbox?.unread ?? 0;

  useEffect(() => {
    const controller = new AbortController();
    const request = async (showLoading = false) => {
      if (document.hidden) return;
      if (open && showLoading) {
        setLoading(true);
        setError("");
      }
      try {
        const params = open ? new URLSearchParams({ category }) : new URLSearchParams({ limit: "1" });
        if (open && before) params.set("before", String(before));
        const data = await api<NotificationInbox>(`${endpoint}?${params}`, {
          signal: AbortSignal.any([controller.signal, AbortSignal.timeout(10000)]),
        });
        if (!controller.signal.aborted) {
          setInbox(data);
          setError("");
        }
      } catch {
        if (open && showLoading && !controller.signal.aborted) setError("Không tải được thông báo. Vui lòng thử lại.");
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    };
    void request(true);
    const timer = window.setInterval(() => void request(), 30000);
    const refreshWhenVisible = () => void request(true);
    document.addEventListener("visibilitychange", refreshWhenVisible);
    return () => {
      controller.abort();
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", refreshWhenVisible);
    };
  }, [before, category, endpoint, open, revision]);

  async function markRead(item?: OrderNotification) {
    if (item?.read || reading !== undefined) return;
    setReading(item?.id ?? "all");
    setReadError("");
    try {
      const action = item ? `${item.id}/read` : "read-all";
      await api<void>(`${endpoint}/${action}`, { method: "POST", signal: AbortSignal.timeout(10000) });
      if (!item) {
        setInbox(current => current && {
          ...current,
          unread: 0,
          unreadByCategory: { ORDER: 0, REVIEW: 0, PAYROLL: 0 },
          items: current.items.map(row => ({ ...row, read: true })),
        });
        setRevision(value => value + 1);
        return;
      }
      setInbox(current => current && {
        ...current,
        unread: Math.max(0, current.unread - 1),
        unreadByCategory: {
          ...current.unreadByCategory,
          [item.category]: Math.max(0, (current.unreadByCategory?.[item.category] ?? 0) - 1),
        },
        items: current.items.map(row => row.id === item.id ? { ...row, read: true } : row),
      });
    } catch {
      setReadError(item ? "Chưa đánh dấu được thông báo. Vui lòng thử lại."
        : "Chưa đánh dấu được tất cả thông báo. Vui lòng thử lại.");
    } finally {
      setReading(undefined);
    }
  }

  function show() {
    if (unread > 0 && unread === inbox?.unreadByCategory?.PAYROLL) setCategory("PAYROLL");
    setLoading(true);
    setOpen(true);
    dialog.current?.showModal();
  }

  return (
    <>
      <button type="button" className={`cartbtn ${styles.bell}`} aria-haspopup="dialog" aria-expanded={open}
        aria-label={unread ? `Thông báo, ${unread} chưa đọc` : "Thông báo"} onClick={show}>
        <svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor"
          strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
          <path d="M18 8a6 6 0 0 0-12 0c0 7-3 8-3 9h18c0-1-3-2-3-9M10 21h4" />
        </svg>
        {unread > 0 && <span className="cartbtn-count" aria-hidden="true">{unread > 99 ? "99+" : unread}</span>}
      </button>
      <dialog ref={dialog} className={styles.dialog} aria-labelledby="notification-title"
        onClose={() => { setOpen(false); setHistory([]); }}>
        <header className={styles.heading}>
          <h2 id="notification-title">Thông báo</h2>
          <button type="button" className="chip" onClick={() => dialog.current?.close()}>Đóng</button>
        </header>
        <div className={styles.toolbar}>
          {showCategories && <div className={styles.categories} role="group" aria-label="Mục thông báo">
            {categories.map(value => {
              const count = inbox?.unreadByCategory?.[value] ?? 0;
              const label = categoryLabels[value];
              return <button key={value} type="button" className="chip" aria-pressed={category === value}
                aria-label={count ? `${label}, ${count} chưa đọc` : label}
                onClick={() => {
                  if (value === category) return;
                  setLoading(true);
                  setCategory(value);
                  setHistory([]);
                  setReadError("");
                }}>
                {label}{count > 0 && <span aria-hidden="true">{count > 99 ? "99+" : count}</span>}
              </button>;
            })}
          </div>}
          <button type="button" className="chip" disabled={loading || unread === 0 || reading !== undefined}
            onClick={() => void markRead()}>{reading === "all" ? "Đang lưu…" : "Đánh dấu tất cả đã đọc"}</button>
        </div>
        {loading ? <p role="status">Đang tải thông báo…</p> : error ? (
          <p role="alert">{error} <button type="button" className="chip" onClick={() => setRevision(value => value + 1)}>Thử lại</button></p>
        ) : inbox?.items.length ? (
          <ul className={styles.list}>
            {inbox.items.map(item => (
              <li key={item.id} className={item.read ? styles.item : `${styles.item} ${styles.unread}`}>
                <Link href={destination(item, role)} className={styles.link} prefetch={false}
                  onNavigate={() => { void markRead(item); dialog.current?.close(); }}>
                  <strong>{title(item, role)}</strong>
                  <small>
                    {item.exchangeId ? `Đổi hàng #${item.exchangeId} · ` : ""}
                    {item.orderId != null && `Đơn #${item.orderId} · `}
                    <time dateTime={item.createdAt}>{dateFormat.format(new Date(item.createdAt))}</time>
                  </small>
                </Link>
                {!item.read && <button type="button" className="chip" disabled={reading !== undefined}
                  aria-label={item.category === "PAYROLL" ? `Đánh dấu đã đọc thông báo ${title(item, role)}` : `Đánh dấu đã đọc thông báo đơn #${item.orderId}`}
                  onClick={() => void markRead(item)}>{reading === item.id ? "Đang lưu…" : "Đánh dấu đã đọc"}</button>}
              </li>
            ))}
          </ul>
        ) : <p>Chưa có thông báo về {categoryLabels[category].toLowerCase()}.</p>}
        {readError && <p role="alert">{readError}</p>}
        {!loading && !error && (history.length > 0 || inbox?.nextBefore != null) && (
          <nav className={styles.pagination} aria-label="Phân trang thông báo">
            <button type="button" className="chip" disabled={!history.length}
              onClick={() => setHistory(current => current.slice(0, -1))}>Mới hơn</button>
            <button type="button" className="chip" disabled={inbox?.nextBefore == null}
              onClick={() => { if (inbox?.nextBefore != null) setHistory(current => [...current, inbox.nextBefore!]); }}>Cũ hơn</button>
          </nav>
        )}
      </dialog>
    </>
  );
}
