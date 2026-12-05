import type { ReactNode } from "react";

export function DashboardTable({ label, columns, children, wide = false, className = "" }: {
  label: string;
  columns: string[];
  children: ReactNode;
  wide?: boolean;
  className?: string;
}) {
  return (
    <div className={["table-scroll dashboard-table", wide && "dashboard-table-wide", className].filter(Boolean).join(" ")}
      role="region" aria-label={label} tabIndex={0}>
      <table role="table">
        <thead role="rowgroup"><tr role="row">{columns.map(column => <th key={column} scope="col">{column}</th>)}</tr></thead>
        <tbody role="rowgroup">{children}</tbody>
      </table>
    </div>
  );
}

export function DashboardPager({ label, page, more, busy, onPage }: {
  label: string;
  page: number;
  more: boolean;
  busy?: boolean;
  onPage: (page: number) => void;
}) {
  if (!page && !more) return null;
  return (
    <nav className="pagination dashboard-pagination" aria-label={label}>
      <button type="button" className="chip" disabled={busy || !page} onClick={() => onPage(page - 1)}>← Trước</button>
      <span>Trang {page + 1}</span>
      <button type="button" className="chip" disabled={busy || !more} onClick={() => onPage(page + 1)}>Sau →</button>
    </nav>
  );
}
