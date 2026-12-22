"use client";

import { Fragment, useEffect, useState, type FormEvent } from "react";
import {
  DashboardPager,
  DashboardTable,
} from "@/components/layout/DashboardTable";
import { api, json, message, money } from "@/lib/api";
import type { ShipperPayroll, PayrollTerms } from "@/types";

import { PayrollAmount } from "./PayrollAmount";
import { vietnamToday } from "./types";
import "./delivery.css";

import { useLocalTableFilter, offsetFilterPages, usePagedTableFilter } from "@/features/admin/TableFilter";
import type { FilterField } from "@/features/admin/table-filter";

const payModes = { FIXED: "Cố định", MONTHLY: "Tháng theo tỷ lệ giờ công", DAILY: "Theo ngày công", HOURLY: "Theo giờ" };
const pageSize = 25;
const payrollPage = offsetFilterPages<ShipperPayroll>(pageSize);
const payrollFields: FilterField<ShipperPayroll>[] = [
  ["Nhân sự", "text", row => row.shipperName],
  ["Số đơn đã giao", "number", row => row.deliveryCount],
  ["Lương cơ bản", "number", row => row.revision > 0 ? row.basePay : null],
  ["Tiền mỗi đơn", "number", row => row.revision > 0 ? row.perDeliveryPay : null],
  ["Tổng lương", "number", row => row.revision > 0 ? row.totalPay : null],
  ["Ngày trả lương", "date", row => row.paidAt],
  ["Trạng thái", "choice", row => row.paidAt ? "PAID" : row.revision > 0 ? "UNPAID" : "NEW",
    { PAID: "Đã trả", UNPAID: "Chưa trả", NEW: "Chưa lập bảng lương" }],
];
const amountColumns = [
  "Đơn giao thành công",
  "Lương cơ bản",
  "Tiền mỗi đơn",
  "Tiền khen thưởng",
  "Tổng lương",
  "Trạng thái",
];
const paidDate = new Intl.DateTimeFormat("vi-VN", {
  dateStyle: "short",
  timeZone: "Asia/Ho_Chi_Minh",
});

function PayrollEditor({
  row,
  closedMonth,
  onUpdate,
}: {
  row: ShipperPayroll;
  closedMonth: boolean;
  onUpdate: (row: ShipperPayroll) => void;
}) {
  const [base, setBase] = useState(String(row.basePay));
  const [budget, setBudget] = useState(String(row.qualityBudget ?? 0));
  const [rate, setRate] = useState(String(row.perDeliveryPay));
  const [proof, setProof] = useState<File>();
  const employee = row.role === "EMPLOYEE";
  const [terms, setTerms] = useState<PayrollTerms | undefined>(row.terms);
  const hours = row.breakdown;
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const dirty =
    (employee && JSON.stringify(terms) !== JSON.stringify(row.terms)) ||
    budget === "" || Number(budget) !== (row.qualityBudget ?? 0) ||
    base === "" ||
    rate === "" ||
    Number(base) !== row.basePay ||
    Number(rate) !== row.perDeliveryPay;
  const path = `/admin/shipper-payroll/${row.shipperId}`;
  const month = `?month=${encodeURIComponent(row.month)}`;

  function paymentRequest() {
    const payment = {
      deliveryCount: row.deliveryCount,
      reductionPercent: row.reductionPercent ?? 0,
      faultCount: row.faultCount ?? 0,
      revision: row.revision,
      fingerprint: row.fingerprint,
    };
    if (!proof) return json("POST", payment);
    const body = new FormData();
    body.append("payment", new Blob([JSON.stringify(payment)], { type: "application/json" }));
    body.append("proof", proof);
    return { method: "POST", body };
  }

  async function submit(paid: boolean) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      const updated = paid
        ? await api<ShipperPayroll>(path + "/paid" + month, paymentRequest())
        : await api<ShipperPayroll>(
            path + month,
            json("PUT", {
              basePay: Number(base),
              terms: employee ? terms : undefined,
              qualityBudget: Number(budget),
              perDeliveryPay: Number(rate),
              revision: row.revision,
            }),
          );
      setTerms(updated.terms);
      onUpdate(updated);
      setNotice("Đã lưu bảng lương.");
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  function confirmPaid() {
    if (
      window.confirm(
        `Xác nhận đã trả ${money(row.totalPay)} cho ${row.shipperName}? Bảng lương sẽ được khóa.`,
      )
    ) {
      void submit(true);
    }
  }

  return (
    <form
      className="delivery-form"
      aria-label={`Bảng lương của ${row.shipperName}`}
      onSubmit={(event) => {
        event.preventDefault();
        void submit(false);
      }}
    >
      {employee && terms && <label>Cách tính lương
        <select value={terms.mode} disabled={busy} onChange={e=>setTerms({...terms,mode:e.target.value as PayrollTerms["mode"]})}>
          {Object.entries(payModes).map(([key,name])=><option key={key} value={key}>{name}</option>)}
        </select>
      </label>}
      <PayrollAmount label={employee && terms?.mode==="HOURLY"?"Đơn giá mỗi giờ":employee && terms?.mode==="DAILY"?"Đơn giá mỗi ngày":"Lương cơ bản"} value={base} max={1_000_000_000} disabled={busy} onChange={setBase} />
      {employee && terms && <>
        <p>Đã chấm {hours?.regularMinutes ?? 0} phút chính ca · {hours?.extraMinutes ?? 0} phút tăng ca. Còn {hours?.pending ?? 0} ca chưa hoàn tất.</p>
        <label><input type="checkbox" checked={terms.paidLeave} disabled={busy} onChange={e=>setTerms({...terms,paidLeave:e.target.checked})}/> Tính công cho ca nghỉ đã duyệt</label>
        <label>Số phút tăng ca được duyệt<input type="number" min={0} max={hours?.extraMinutes ?? 0} required disabled={busy} value={terms.approvedMinutes} onChange={e=>setTerms({...terms,approvedMinutes:Number(e.target.value)})}/></label>
        <PayrollAmount label="Đơn giá mỗi giờ tăng ca" value={String(terms.overtimeRate)} max={10_000_000} disabled={busy} onChange={v=>setTerms({...terms,overtimeRate:Number(v)})}/>
        <PayrollAmount label="Phụ cấp" value={String(terms.allowance)} max={1_000_000_000} disabled={busy} onChange={v=>setTerms({...terms,allowance:Number(v)})}/>
        <PayrollAmount label="Thưởng KPI" value={String(terms.kpiBonus)} max={1_000_000_000} disabled={busy} onChange={v=>setTerms({...terms,kpiBonus:Number(v)})}/>
        <label>Ghi chú bảng lương<input value={terms.note ?? ""} maxLength={500} disabled={busy} onChange={e=>setTerms({...terms,note:e.target.value})}/></label>
      </>}
      {!employee && <PayrollAmount label="Tiền mỗi đơn giao thành công" value={rate} max={10_000_000} disabled={busy} onChange={setRate} />}
      <PayrollAmount label="Tiền khen thưởng" value={budget} max={1_000_000_000} disabled={busy} onChange={setBudget} />
      {closedMonth && row.revision > 0 && (
        <label>Ảnh chuyển khoản {employee && "(bắt buộc)"} · JPEG hoặc PNG, tối đa 5 MB
          <input type="file" accept="image/jpeg,image/png" disabled={busy}
            onChange={event => setProof(event.target.files?.[0])} />
        </label>
      )}
      <div className="delivery-order-actions">
        <button disabled={busy || (!!row.revision && !dirty)}>
          Lưu bảng lương
        </button>
        {closedMonth && row.revision > 0 && (
          <button
            type="button"
            className="delivery-secondary"
            disabled={busy || dirty || (employee && !proof)}
            onClick={confirmPaid}
          >
            Xác nhận đã trả
          </button>
        )}
      </div>
      {error && (
        <p role="alert" className="delivery-error">
          {error}
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
    </form>
  );
}

export function ShipperPayrollPage({ admin = false, employee = false, initialMonth }: {
  admin?: boolean;
  employee?: boolean;
  initialMonth?: string;
}) {
  const currentMonth = vietnamToday().slice(0, 7);
  const period = initialMonth && /^\d{4}-(0[1-9]|1[0-2])$/.test(initialMonth)
    && initialMonth >= "2000-01" && initialMonth <= currentMonth ? initialMonth : currentMonth;
  const [input, setInput] = useState(period);
  const [query, setQuery] = useState({ month: period, page: 0 });
  const [normalRows, setRows] = useState<ShipperPayroll[]>([]);
  const [selected, setSelected] = useState<number>();
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const title = admin ? "Lương nhân viên & shipper" : "Lương của tôi";
  const Root = admin ? "section" : "main";
  const [revision, setRevision] = useState(0);
  const path = `/admin/shipper-payroll?month=${encodeURIComponent(query.month)}`;
  const advanced = usePagedTableFilter("bảng lương", payrollFields, path, payrollPage, revision);
  const personal = useLocalTableFilter("lương của tôi", payrollFields, normalRows);
  const rows = advanced.active ? advanced.rows ?? [] : admin || employee ? normalRows : personal.rows ?? [];

  useEffect(() => {
    if (advanced.active) return;
    const request = new AbortController();
    setLoading(true);
    const month = encodeURIComponent(query.month);
    const options = { signal: request.signal };
    const response = admin
      ? api<ShipperPayroll[]>(
          `/admin/shipper-payroll?month=${month}&page=${query.page}`,
          options,
        )
      : api<ShipperPayroll>(`/staff/me/payroll?month=${month}`, options).then(
          (row) => [row],
        );
    void response
      .then((result) => {
        if (!request.signal.aborted) setRows(result);
      })
      .catch((error) => {
        if (!request.signal.aborted) setError(message(error));
      })
      .finally(() => {
        if (!request.signal.aborted) setLoading(false);
      });
    return () => request.abort();
  }, [admin, advanced.active, query]);

  function load(month: string, page: number) {
    setLoading(true);
    setError("");
    setRows([]);
    setSelected(undefined);
    setQuery({ month, page });
  }

  function changeMonth(event: FormEvent) {
    event.preventDefault();
    if (
      !/^\d{4}-(0[1-9]|1[0-2])$/.test(input) ||
      input < "2000-01" ||
      input > currentMonth
    ) {
      setError("Chọn tháng từ tháng 01/2000 đến tháng hiện tại.");
      return;
    }
    load(input, 0);
  }

  function updateRow(updated: ShipperPayroll) {
    if (advanced.active) setRevision(value => value + 1);
    setRows((current) =>
      current.map((row) =>
        row.shipperId === updated.shipperId &&
        row.month === updated.month &&
        row.revision <= updated.revision
          ? updated
          : row,
      ),
    );
  }

  const columns = admin
    ? ["Nhân sự", ...amountColumns, "Thao tác"]
    : employee ? amountColumns.filter((_, index) => index !== 0 && index !== 2) : amountColumns;
  const amountClass = admin ? "dashboard-number" : "shipper-table-amount";
  return (
    <Root
      className={`delivery-page ${admin ? "admin-delivery-page" : "shipper-workspace-page"}`}
    >
      <header className="dashboard-heading">
        <h1>{title}</h1>
      </header>
      <p>
        {employee ? "Tổng lương gồm lương theo chế độ đã chọn, tăng ca đã duyệt, phụ cấp và các khoản thưởng." :
          "Tổng lương gồm lương tính công, tăng ca, phụ cấp, tiền thưởng và tiền giao nhận của shipper."}{" "}
        Trong tháng xác nhận lỗi, mỗi lỗi nhẹ làm giảm 10% tiền khen thưởng, lỗi nặng giảm 30%, lỗi nghiêm trọng giảm 100%.
        Tổng mức giảm tối đa là 100% tiền khen thưởng. Kỳ đã trả giữ nguyên.
      </p>
      {admin && <p>Có thể ghi nhận đã trả lương sau khi kỳ lương kết thúc.</p>}
      <form className="delivery-search" onSubmit={changeMonth}>
        <label>
          Kỳ lương
          <input
            type="month"
            min="2000-01"
            max={currentMonth}
            value={input}
            required
            onChange={(event) => setInput(event.target.value)}
          />
        </label>
        <button disabled={advanced.active ? advanced.loading : loading}>Xem kỳ lương</button>
      </form>
      {admin ? advanced.control : !employee && personal.control}
      {!advanced.active && loading && <p role="status">Đang tải bảng lương…</p>}
      {error && (
        <p role="alert" className="delivery-error">
          {error}
        </p>
      )}
      {!advanced.active && !personal.active && !loading && !error && !rows.length && (
        <p>Chưa có nhân sự ở trang này.</p>
      )}
      {!!rows.length && (
        <DashboardTable
          label={`Bảng lương tháng ${query.month.split("-").reverse().join("/")}`}
          columns={columns}
          className={admin ? undefined : "shipper-order-table shipper-payroll-table"}
          wide
        >
          {rows.slice(0, pageSize).map((row) => {
            const saved = row.revision > 0;
            const expanded = admin && !row.paidAt && selected === row.shipperId;
            return (
              <Fragment key={row.shipperId}>
                <tr>
                  {admin && (
                    <th scope="row">
                      {row.shipperName} · #{row.shipperId}
                      <small>{row.role === "EMPLOYEE" ? "Nhân viên" : "Shipper"}</small>
                    </th>
                  )}
                  {!employee && <td className={amountClass}>{row.deliveryCount}</td>}
                  <td className={amountClass}>
                    {saved ? money(row.basePay) : "—"}
                  </td>
                  {!employee && <td className={amountClass}>
                    {saved ? money(row.perDeliveryPay) : "—"}
                  </td>}
                  <td className={amountClass}>
                    {saved ? money(row.qualityBonus ?? 0) : "—"}
                    <small>{row.faultCount ?? 0} lỗi · Giảm {row.reductionPercent ?? 0}%</small>
                    {saved && <small>Trước khi giảm {money(row.qualityBudget ?? 0)}</small>}
                  </td>
                  <td className={amountClass}>
                    {saved ? money(row.totalPay) : "—"}
                    {saved && row.role==="EMPLOYEE" && row.breakdown && row.terms && <details>
                      <summary>Chi tiết công</summary>
                      <small>{payModes[row.terms.mode]} · {row.breakdown.days} ngày · {row.breakdown.regularMinutes} phút chính ca</small>
                      <small>Lương tính công {money(row.breakdown.timePay)}</small>
                      <small>Tăng ca {money(row.breakdown.overtimePay)}</small>
                      <small>Phụ cấp {money(row.terms.allowance)} · KPI {money(row.terms.kpiBonus)}</small>
                      {row.terms.note && <small>{row.terms.note}</small>}
                    </details>}
                  </td>
                  <td>
                    {row.paidAt ? (
                      <>
                        Đã trả ·{" "}
                        <time dateTime={row.paidAt}>
                          {paidDate.format(new Date(row.paidAt))}
                        </time>
                      </>
                    ) : saved ? (
                      "Chưa trả"
                    ) : (
                      "Chưa lập bảng lương"
                    )}
                  </td>
                  {admin && (
                    <td>
                      {row.paidAt ? (
                        "—"
                      ) : (
                        <button
                          type="button"
                          className="delivery-secondary"
                          aria-expanded={expanded}
                          onClick={() =>
                            setSelected(expanded ? undefined : row.shipperId)
                          }
                        >
                          {expanded
                            ? "Đóng"
                            : saved
                              ? "Chỉnh sửa"
                              : "Lập bảng lương"}
                        </button>
                      )}
                    </td>
                  )}
                </tr>
                {expanded && (
                  <tr>
                    <td colSpan={columns.length}>
                      <PayrollEditor
                        row={row}
                        closedMonth={query.month < currentMonth}
                        onUpdate={updateRow}
                      />
                    </td>
                  </tr>
                )}
              </Fragment>
            );
          })}
        </DashboardTable>
      )}
      {admin && (advanced.active ? advanced.pager : (
        <DashboardPager
          label="Phân trang bảng lương"
          page={query.page}
          more={rows.length > pageSize}
          busy={loading}
          onPage={(page) => load(query.month, page)}
        />
      ))}
    </Root>
  );
}
