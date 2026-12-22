"use client";

import { offsetFilterPages, usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";
import Link from "next/link";
import { useState } from "react";
import { DashboardPager } from "@/components/layout/DashboardTable";
import { useDashboardRows } from "@/features/admin/useDashboardRows";
import type { ExchangeDelivery, ExchangePickup } from "@/types";
import { exchangeHref, exchangeTasks, type ExchangeTask } from "./exchange-tasks";
import { ShipperOrderTable } from "./ShipperOrderTable";
import { formatDeliveryDate } from "./types";
import styles from "./shipper-returns.module.css";

const pickupTime = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short", timeStyle: "short", timeZone: "Asia/Ho_Chi_Minh",
});

function taskSchedule(row: ExchangePickup | ExchangeDelivery) {
  if ("promisedDate" in row) {
    const date = row.revisedEta ?? row.promisedDate;
    return <>
      {!row.revisedEta && row.etaFrom && row.etaFrom !== date &&
        <><time dateTime={row.etaFrom}>{formatDeliveryDate(row.etaFrom)}</time> – </>}
      <time dateTime={date}>{formatDeliveryDate(date)}</time>
    </>;
  }
  return row.returnPickupDate
    ? <time dateTime={row.returnPickupDate}>{formatDeliveryDate(row.returnPickupDate)}</time>
    : "Chưa hẹn ngày";
}

type TaskRow = ExchangePickup | ExchangeDelivery;
const taskPage = offsetFilterPages<TaskRow>(25);
const taskFields: FilterField<TaskRow>[] = [
  ["Đơn hoàn", "number", r => r.id],
  ["Đơn gốc", "number", r => r.orderId],
  ["Người nhận", "text", r => r.recipient],
  ["Số điện thoại", "text", r => r.phone],
  ["Địa chỉ", "text", r => r.address],
  ["Ngày hẹn", "date", r => "promisedDate" in r ? r.revisedEta ?? r.promisedDate : r.returnPickupDate],
  ["Trạng thái", "choice", r => ("promisedDate" in r ? r.deliveredAt : r.returnPickedUpAt) ? "done" : "waiting",
    {done: "Đã hoàn tất", waiting: "Đang chờ"}],
];

export function ExchangeTasks({ kind }: { kind: ExchangeTask }) {
  const task = exchangeTasks[kind];
  const isPickup = kind === "pickup";
  const [page, setPage] = useState(0);
  const path = `/shipper/${task.route}?includeCompleted=true`;
  const { rows: normalRows, revision, more, loading, error, refresh } = useDashboardRows<ExchangePickup | ExchangeDelivery>(path, page);
  const advanced = usePagedTableFilter(task.title, taskFields, path, taskPage, revision);
  const rows = advanced.active ? advanced.rows : normalRows;
  const headingId = `${task.route}-heading`;
  const columns = [
    "Đơn hoàn", "Đơn gốc", "Người nhận", "Số điện thoại", "Địa chỉ", task.schedule,
    ...(isPickup ? ["Thời điểm lấy hàng"] : []), "Trạng thái",
  ];

  return (
    <section className={styles.queue} aria-labelledby={headingId} data-task={kind}>
      <header className={styles.sectionHeading}>
        <h2 id={headingId}>{task.title}</h2>
        <button className="chip" type="button" onClick={refresh} disabled={loading}>Làm mới</button>
      </header>
      {advanced.control}
      {!advanced.active && loading && <p className={styles.queueMessage} role="status">Đang tải danh sách…</p>}
      {error && <p className={styles.queueMessage} role="alert">{error}</p>}
      {rows && <ShipperOrderTable label={task.title} columns={columns} className={styles.taskTable}>
        {rows.map(row => {
          const pickedUpAt = "returnPickedUpAt" in row ? row.returnPickedUpAt : undefined;
          const deliveredAt = "deliveredAt" in row ? row.deliveredAt : undefined;
          const status = deliveredAt ? "Đã giao" : pickedUpAt ? task.done : task.pending;
          return (
            <tr key={row.id} role="row">
              <th scope="row"><Link className="shipper-order-link" href={exchangeHref(row.id, kind)}
                aria-label={`Xem chi tiết đơn hoàn #${row.id}`}>#{row.id}</Link></th>
              <td><Link className="textlink" href={`${exchangeHref(row.id)}/order?task=${kind}`}
                aria-label={`Xem đơn gốc #${row.orderId}`}>#{row.orderId}</Link></td>
              <td>{row.recipient}</td>
              <td>{row.phone ? <a className="textlink" href={`tel:${row.phone}`}>{row.phone}</a> : "—"}</td>
              <td>{row.address}</td>
              <td>{taskSchedule(row)}</td>
              {isPickup && <td>{pickedUpAt
                ? <time dateTime={pickedUpAt}>{pickupTime.format(new Date(pickedUpAt))}</time> : "—"}</td>}
              <td><span className={styles.status} data-completed={!!(pickedUpAt || deliveredAt)}>{status}</span></td>
            </tr>
          );
        })}
        {rows.length === 0 && <tr><td colSpan={columns.length}>
          {isPickup ? "Chưa có đơn lấy hàng trả." : task.empty}
        </td></tr>}
      </ShipperOrderTable>}
      {advanced.active ? advanced.pager : (more || page > 0) && <DashboardPager label={`Phân trang ${task.title.toLowerCase()}`} page={page} more={more}
        busy={loading} onPage={setPage} />}
    </section>
  );
}
