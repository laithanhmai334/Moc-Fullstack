"use client";

import { useRef, useState } from "react";
import { message } from "@/lib/api";
import { compileTableSort, type FilterField, type TableSortRule } from "./table-filter";
import styles from "./table-filter.module.css";

const newRule = (id: number) => ({ id, field: "", direction: "asc" as const });
type SortRow = TableSortRule & { id: number };

export function useTableSorting<Row>(label: string, fields: readonly FilterField<Row>[], onChange?: () => void) {
  const nextId = useRef(1);
  const [rules, setRules] = useState<SortRow[]>([newRule(0)]);
  const [error, setError] = useState("");
  const [applied, setApplied] = useState<{ sort: (rows: readonly Row[]) => Row[]; size: number }>();

  function update(id: number, values: Partial<TableSortRule>) {
    setRules(current => current.map(row => row.id === id ? { ...row, ...values } : row));
    setError("");
  }

  function move(index: number, direction: -1 | 1) {
    setRules(current => {
      const rows = [...current];
      const target = index + direction;
      [rows[index], rows[target]] = [rows[target], rows[index]];
      return rows;
    });
    setError("");
  }

  const control = (
    <details className={styles.filter}>
      <summary>Sắp xếp{applied && <span className={styles.count}> · {applied.size} trường</span>}
        <span className={styles.srOnly}> cho {label}</span>
      </summary>
      <form className={styles.form} aria-label={`Sắp xếp cho ${label}`} onSubmit={event => {
        event.preventDefault();
        try {
          setApplied({ sort: compileTableSort(fields, rules), size: rules.length });
          setError("");
          onChange?.();
        } catch (failure) {
          setError(message(failure));
        }
      }}>
        {rules.map((rule, index) => (
          <div key={rule.id} className={styles.sortRule} role="group" aria-label={`Ưu tiên ${index + 1}`}>
            <span className={styles.index} aria-hidden="true">{index + 1}</span>
            <label>Trường
              <select value={rule.field} onChange={event => update(rule.id, { field: event.target.value })}>
                <option value="">Chọn trường</option>
                {fields.map(([name], field) => <option key={name} value={field}
                  disabled={rules.some(row => row.id !== rule.id && row.field === String(field))}>{name}</option>)}
              </select>
            </label>
            <label>Thứ tự
              <select value={rule.direction} onChange={event => update(rule.id, {
                direction: event.target.value === "desc" ? "desc" : "asc",
              })}>
                <option value="asc">Tăng dần</option>
                <option value="desc">Giảm dần</option>
              </select>
            </label>
            <div className={styles.sortActions}>
              <button type="button" className="chip" disabled={index === 0}
                aria-label={`Tăng ưu tiên cho dòng ${index + 1}`} onClick={() => move(index, -1)}>↑</button>
              <button type="button" className="chip" disabled={index === rules.length - 1}
                aria-label={`Giảm ưu tiên cho dòng ${index + 1}`} onClick={() => move(index, 1)}>↓</button>
              <button type="button" className="chip" disabled={rules.length === 1}
                aria-label={`Xóa mức ưu tiên ${index + 1}`} onClick={() => {
                  setRules(current => current.filter(row => row.id !== rule.id));
                  setError("");
                }}>Xóa</button>
            </div>
          </div>
        ))}
        <button type="button" className={`chip ${styles.add}`} disabled={rules.length >= fields.length} onClick={() => {
          const row = newRule(nextId.current++);
          setRules(current => [...current, row]);
          setError("");
        }}>+ Thêm trường sắp xếp</button>
        {rules.length > 1 && <small>Dùng trường tiếp theo khi các dòng có cùng giá trị ở trường ưu tiên trước.</small>}
        {error && <p className="error" role="alert">{error}</p>}
        <div className={styles.actions}>
          <button type="submit" className="primary">Áp dụng sắp xếp</button>
          <button type="button" className="chip" onClick={() => {
            setRules([newRule(nextId.current++)]);
            setApplied(undefined);
            setError("");
            onChange?.();
          }}>Xóa sắp xếp</button>
        </div>
      </form>
    </details>
  );

  return { applied, control };
}
