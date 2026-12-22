"use client";

import { useEffect, useId, useMemo, useRef, useState } from "react";
import { DashboardPager } from "@/components/layout/DashboardTable";
import { api, message } from "@/lib/api";
import { useTableSorting } from "./TableSorting";
import { compileTableFilter, needsValue, operatorsFor, type FilterCondition, type FilterField } from "./table-filter";
import styles from "./table-filter.module.css";

const newCondition = (id: number): FilterCondition => ({ id, field: "", operator: "", value: "" });

function useTableFilter<Row>(label: string, fields: readonly FilterField<Row>[], onChange?: () => void) {
  const id = useId();
  const nextId = useRef(1);
  const [conditions, setConditions] = useState([newCondition(0)]);
  const [logic, setLogic] = useState("");
  const [error, setError] = useState("");
  const [applied, setApplied] = useState<{ test: (row: Row) => boolean; size: number }>();

  function patch(id: number, values: Partial<FilterCondition>) {
    setConditions(current => current.map(condition => condition.id === id ? { ...condition, ...values } : condition));
    setError("");
  }

  const control = (
    <details className={styles.filter}>
      <summary>Bộ lọc nâng cao{applied && <span className={styles.count}> · {applied.size} điều kiện</span>}
        <span className={styles.srOnly}> cho {label}</span>
      </summary>
      <form className={styles.form} aria-label={`Bộ lọc nâng cao cho ${label}`} onSubmit={event => {
        event.preventDefault();
        try {
          setApplied({ test: compileTableFilter(fields, conditions, logic), size: conditions.length });
          setError("");
          onChange?.();
        } catch (failure) {
          setError(message(failure));
        }
      }}>
        {conditions.map((condition, index) => {
          const definition = condition.field === "" ? undefined : fields[Number(condition.field)];
          const kind = definition?.[1];
          const options = definition?.[3];
          return (
            <div key={condition.id} className={styles.condition} role="group" aria-label={`Điều kiện ${index + 1}`}
              data-range={condition.operator === "between" || undefined}>
              <span className={styles.index} aria-hidden="true">{index + 1}</span>
              <label>Trường
                <select value={condition.field} onChange={event => {
                  const field = event.target.value;
                  const kind = fields[Number(field)]?.[1];
                  patch(condition.id, { field, operator: field && kind ? operatorsFor(kind)[0].key : "", value: "", endValue: "" });
                }}>
                  <option value="">Chọn trường</option>
                  {fields.map(([name], index) => <option key={name} value={index}>{name}</option>)}
                </select>
              </label>
              <label>Toán tử
                <select disabled={!kind} value={condition.operator}
                  onChange={event => patch(condition.id, { operator: event.target.value })}>
                  {kind ? operatorsFor(kind).map(({ key, label }) => <option key={key} value={key}>{label}</option>)
                    : <option value="">Chọn toán tử</option>}
                </select>
              </label>
              {condition.operator === "between" ? (
                <div className={styles.dateRange}>
                  <label>Từ ngày
                    <input type="date" value={condition.value} onChange={event => patch(condition.id, { value: event.target.value })} />
                  </label>
                  <label>Đến ngày
                    <input type="date" value={condition.endValue ?? ""} onChange={event => patch(condition.id, { endValue: event.target.value })} />
                  </label>
                </div>
              ) : <label>Giá trị
                {options && needsValue(condition.operator) ? (
                  <select value={condition.value} onChange={event => patch(condition.id, { value: event.target.value })}>
                    <option value="">Chọn giá trị</option>
                    {Object.entries(options).map(([key, text]) => <option key={key} value={key}>{text}</option>)}
                  </select>
                ) : (
                  <input type={kind === "number" || kind === "date" ? kind : "text"}
                    step={kind === "number" ? "any" : undefined} maxLength={200}
                    disabled={!kind || !needsValue(condition.operator)}
                    value={needsValue(condition.operator) ? condition.value : ""}
                    onChange={event => patch(condition.id, { value: event.target.value })} />
                )}
              </label>}
              <button type="button" className="chip" aria-label={`Xóa điều kiện ${index + 1}`}
                disabled={conditions.length === 1} onClick={() => {
                  setConditions(current => current.filter(row => row.id !== condition.id));
                  setError("");
                }}>Xóa</button>
            </div>
          );
        })}
        <button type="button" className={`chip ${styles.add}`} disabled={conditions.length >= 20} onClick={() => {
          const row = newCondition(nextId.current++);
          setConditions(current => [...current, row]);
        }}>+ Thêm điều kiện</button>
        <label>Logic kết hợp
          <input value={logic} maxLength={300} placeholder="1 AND (2 OR 3)" aria-describedby={id}
            onChange={event => { setLogic(event.target.value); setError(""); }} />
        </label>
        <small id={id}>Để trống để dùng AND. Dùng số thứ tự điều kiện cùng AND, OR, NOT và ngoặc. Các phép kết hợp cùng cấp chạy từ trái sang phải.</small>
        {error && <p className="error" role="alert">{error}</p>}
        <div className={styles.actions}>
          <button type="submit" className="primary">Áp dụng bộ lọc</button>
          <button type="button" className="chip" onClick={() => {
            setConditions([newCondition(nextId.current++)]);
            setLogic("");
            setError("");
            setApplied(undefined);
            onChange?.();
          }}>Xóa bộ lọc</button>
        </div>
      </form>
    </details>
  );
  return { applied, control };
}

function resultCount(count: number) {
  return <p className={styles.result} role="status">{count ? `${count} kết quả phù hợp.` : "Không có kết quả phù hợp bộ lọc."}</p>;
}

export function useLocalTableFilter<Row>(
  label: string, fields: readonly FilterField<Row>[], source?: readonly Row[], onChange?: () => void,
) {
  const { applied, control } = useTableFilter(label, fields, onChange);
  const sorting = useTableSorting(label, fields, onChange);
  const order = sorting.applied;
  const rows = useMemo(() => {
    const matched = applied && source ? source.filter(applied.test) : source;
    return order && matched ? order.sort(matched) : matched;
  }, [applied, order, source]);
  return { rows, active: !!applied, control: <>{control}{sorting.control}{applied && rows && resultCount(rows.length)}</> };
}

type PageLoader<Row> = (
  path: string, page: number, cursor: string | undefined, signal: AbortSignal,
) => Promise<{ rows: Row[]; next?: string }>;

export function offsetFilterPages<Row>(size: number, lookahead = true): PageLoader<Row> {
  return async (path, page, _cursor, signal) => {
    const rows = await api<Row[]>(path + (path.includes("?") ? "&" : "?") + "page=" + page, { signal });
    const more = lookahead ? rows.length > size : rows.length === size;
    return { rows: rows.slice(0, size), next: more ? String(page + 1) : undefined };
  };
}

export function usePagedTableFilter<Row>(
  label: string, fields: readonly FilterField<Row>[], path: string,
  loadPage: PageLoader<Row>, revision: number, size = 25,
) {
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const { applied, control } = useTableFilter(label, fields, () => setPage(0));
  const sorting = useTableSorting(label, fields, () => setPage(0));
  const active = !!applied || !!sorting.applied;
  const run = useMemo(() => ({ active, applied, path, revision, retry, loadPage }), [active, applied, path, revision, retry, loadPage]);
  const [result, setResult] = useState<{ run: typeof run; rows?: Row[]; error?: string }>();

  useEffect(() => {
    if (!run.active) return;
    const test = run.applied?.test;
    const request = new AbortController();
    async function search() {
      const matches: Row[] = [];
      let cursor: string | undefined;
      for (let index = 0; ; index++) {
        const timeout = AbortSignal.timeout(20_000);
        const signal = AbortSignal.any([request.signal, timeout]);
        const response = await run.loadPage(run.path, index, cursor, signal).catch(failure => {
          if (timeout.aborted) throw new Error("Tải dữ liệu quá lâu. Vui lòng thử lại.");
          throw failure;
        });
        for (const row of response.rows) {
          if (!test || test(row)) matches.push(row);
        }
        if (response.next === undefined) return matches;
        if (response.next === cursor) throw new Error("Không thể tiếp tục phân trang. Vui lòng thử lại.");
        cursor = response.next;
      }
    }
    void search().then(rows => {
      if (!request.signal.aborted) {
        setPage(0);
        setResult({ run, rows });
      }
    }).catch(failure => {
      if (!request.signal.aborted) setResult({ run, error: message(failure) });
    });
    return () => request.abort();
  }, [run]);

  const current = result?.run === run ? result : undefined;
  const loading = active && !current;
  const matched = current?.rows;
  const order = sorting.applied;
  const rows = useMemo(() => matched && order ? order.sort(matched) : matched, [matched, order]);
  return {
    active,
    filtering: !!applied,
    loading,
    rows: rows?.slice(page * size, (page + 1) * size),
    matchingRows: rows,
    control: <>{control}{sorting.control}
      {loading && <p className={styles.result} role="status">Đang tải dữ liệu qua các trang…</p>}
      {current?.error && <p className="error" role="alert">{current.error}{" "}
        <button type="button" className="chip" onClick={() => setRetry(value => value + 1)}>Thử lại</button>
      </p>}
      {rows && (applied ? resultCount(rows.length)
        : !rows.length && <p className={styles.result} role="status">Không có dữ liệu để sắp xếp.</p>)}
    </>,
    pager: active && rows && <DashboardPager label={`Phân trang kết quả ${label}`}
      page={page} more={rows.length > (page + 1) * size} onPage={setPage} />,
  };
}
