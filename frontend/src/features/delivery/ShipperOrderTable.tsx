"use client";

import type { ReactNode } from "react";
import { DashboardTable } from "@/components/layout/DashboardTable";

export function ShipperOrderTable({ label, columns, children, className = "" }: {
  label: string;
  columns: string[];
  children: ReactNode;
  className?: string;
}) {
  return (
    <DashboardTable label={label} columns={columns} className={`shipper-order-table ${className}`} wide>
      {children}
    </DashboardTable>
  );
}
