"use client";

import type { ReactNode } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";

export function ShipperOrderTable({ label, scheduleLabel, children }: {
  label: string;
  scheduleLabel: string;
  children: ReactNode;
}) {
  return (
    <DashboardTable label={label} columns={["Đơn", "Người nhận", "Trạng thái", scheduleLabel, "Cần thu"]}
      className="shipper-order-table" wide>
      {children}
    </DashboardTable>
  );
}

export function ShipperOrderRow({ orderId, recipient, status, schedule, amount = "—", onOpen }: {
  orderId: number;
  recipient: string;
  status: string;
  schedule: ReactNode;
  amount?: ReactNode;
  onOpen: () => void;
}) {
  return (
    <tr>
      <th scope="row">
        <button type="button" className="dashboard-order-toggle" aria-haspopup="dialog"
          aria-label={`Mở đơn #${orderId}`} onClick={onOpen}>#{orderId}</button>
      </th>
      <td>{recipient}</td>
      <td>{status}</td>
      <td>{schedule}</td>
      <td className="dashboard-number">{amount}</td>
    </tr>
  );
}
