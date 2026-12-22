import { Children, cloneElement, Fragment, isValidElement, type ReactNode } from "react";

type TableChild = { children?: ReactNode; colSpan?: number; role?: string };

function labelRows(children: ReactNode, columns: string[]): ReactNode {
  return Children.map(children, row => {
    if (!isValidElement<TableChild>(row)) return row;
    if (row.type === Fragment) {
      return cloneElement(row, {}, labelRows(row.props.children, columns));
    }
    if (row.type !== "tr") return row;

    const cells = Children.toArray(row.props.children);
    return cloneElement(row, { role: "row" }, cells.map((cell, index) => {
      if (!isValidElement<TableChild>(cell) || (cell.type !== "th" && cell.type !== "td")) {
        return cell;
      }
      const label = cells.length === columns.length && !cell.props.colSpan ? columns[index] : undefined;
      return cloneElement(cell, { role: cell.type === "th" ? "rowheader" : "cell" },
        label ? <>
          <span className="dashboard-cell-label" aria-hidden="true">{label}</span>
          <div className="dashboard-cell-value">{cell.props.children}</div>
        </> : cell.props.children,
      );
    }));
  });
}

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
      <table role="table" aria-label={label}>
        <thead role="rowgroup"><tr role="row">{columns.map(column => <th key={column} scope="col" role="columnheader">{column}</th>)}</tr></thead>
        <tbody role="rowgroup">{wide ? labelRows(children, columns) : children}</tbody>
      </table>
    </div>
  );
}

export function DashboardFacts({ label, children }: { label: string; children: ReactNode }) {
  return <DashboardTable label={label} columns={["Thông tin", "Chi tiết"]} className="dashboard-facts">
    {children}
  </DashboardTable>;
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
