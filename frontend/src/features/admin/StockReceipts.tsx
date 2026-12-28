"use client";

import { ProductPicker } from "./ProductPicker";
import Link from "next/link";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { DashboardPager, DashboardTable } from "@/components/layout/DashboardTable";
import { api, json, message } from "@/lib/api";
import type { Product, StockReceipt, StockReceiptSummary, Supplier } from "@/types";

type Line = { key: number; productId: string; quantity: string; code: string; made: string; expiry: string };
import { offsetFilterPages, useLocalTableFilter, usePagedTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";

const PAGE_SIZE = 25;
const historyPath = "/admin/stock-receipts";
const historyPage = offsetFilterPages<StockReceiptSummary>(PAGE_SIZE);
const historyFields: FilterField<StockReceiptSummary>[] = [
  ["Mã phiếu", "number", row => row.id],
  ["Ngày lập", "date", row => row.createdAt],
  ["Nhà cung cấp", "text", row => row.supplierName],
  ["Nguồn", "choice", row => row.source, { MANUAL: "Thủ công", CSV: "CSV" }],
  ["Số dòng", "number", row => row.lineCount],
  ["Tổng số lượng", "number", row => row.quantity],
  ["Người lập", "text", row => row.createdBy],
  ["Ghi chú", "text", row => row.note],
];
const itemFields: FilterField<StockReceipt["items"][number]>[] = [
  ["SKU", "text", row => row.sku],
  ["Sản phẩm", "text", row => row.productName],
  ["Số lượng", "number", row => row.quantity],
  ["Mã lô", "text", row => row.code],
  ["Ngày sản xuất", "date", row => row.made],
  ["Hạn sử dụng", "date", row => row.expiry],
];
const newLine = (key: number): Line => ({ key, productId: "", quantity: "1", code: "", made: "", expiry: "" });
const today = () => new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Ho_Chi_Minh" }).format(Date.now());
const day = (value?: string | null) => value ? value.split("-").reverse().join("/") : "—";
const dateFormat = new Intl.DateTimeFormat("vi-VN", { timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short", timeStyle: "short" });

export function StockReceipts({ productId }: { productId?: string }) {
  const [supplierId, setSupplierId] = useState("");
  const [lines, setLines] = useState<Line[]>([newLine(0)]);
  const nextLine = useRef(1);
  const receiptHeading = useRef<HTMLHeadingElement>(null);
  const submitKey = useRef<{ body: string; id: string } | null>(null);
  const [note, setNote] = useState("");
  const [products, setProducts] = useState<Product[]>();
  const [suppliers, setSuppliers] = useState<Supplier[]>();
  const [history, setHistory] = useState<StockReceiptSummary[]>();
  const [receipt, setReceipt] = useState<StockReceipt>();
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const advanced = usePagedTableFilter("lịch sử nhập kho", historyFields, historyPath, historyPage, revision);
  const historyRows = advanced.active ? advanced.rows : history?.slice(0, PAGE_SIZE);
  const items = useLocalTableFilter("sản phẩm trong phiếu", itemFields, receipt?.items);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const supplierProducts = products?.filter(product => product.supplier?.id === Number(supplierId)) ?? [];
  const ready = supplierId && lines.every(line => supplierProducts.some(product => String(product.id) === line.productId));

  useEffect(() => {
    const request = new AbortController();
    void Promise.all([
      api<Product[]>("/admin/products", { signal: request.signal }),
      api<Supplier[]>("/admin/suppliers", { signal: request.signal }),
    ]).then(([rows, options]) => {
      if (request.signal.aborted) return;
      if (productId && revision === 0) {
        const product = rows.find(row => String(row.id) === productId);
        if (product?.supplier && options.some(option => option.id === product.supplier?.id)) {
          setSupplierId(String(product.supplier.id));
          setLines([{ ...newLine(0), productId }]);
        } else setError("Không tìm thấy sản phẩm hoặc nhà cung cấp tương ứng.");
      }
      setProducts(rows);
      setSuppliers(options);
    })
      .catch(error => { if (!request.signal.aborted) setError(message(error)); });
    return () => request.abort();
  }, [revision, productId]);

  useEffect(() => {
    if (advanced.active) return;
    const request = new AbortController();
    setHistory(undefined);
    void api<StockReceiptSummary[]>("/admin/stock-receipts?page=" + page, { signal: request.signal })
      .then(setHistory).catch(error => { if (!request.signal.aborted) setError(message(error)); });
    return () => request.abort();
  }, [advanced.active, page, revision]);

  useEffect(() => { if (receipt) receiptHeading.current?.focus(); }, [receipt]);

  function editLine(key: number, patch: Partial<Line>) {
    setLines(current => current.map(line => line.key === key ? { ...line, ...patch } : line));
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy || !ready) return;
    setBusy(true);
    setNotice("");
    setError("");
    try {
      const input = {
        supplierId: Number(supplierId),
        note,
        items: lines.map(line => ({ productId: Number(line.productId), quantity: Number(line.quantity), code: line.code.trim(), made: line.made, expiry: line.expiry })),
      };
      const body = JSON.stringify(input);
      if (submitKey.current?.body !== body) submitKey.current = { body, id: crypto.randomUUID() };
      const result = await api<StockReceipt>("/admin/stock-receipts",
        json("POST", { ...input, requestKey: submitKey.current.id }));
      submitKey.current = null;
      setReceipt(result);
      setNotice("Đã ghi phiếu #" + result.summary.id + " và cập nhật tồn kho.");
      setNote("");
      setLines([newLine(nextLine.current++)]);
      setPage(0);
      setRevision(value => value + 1);
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  async function open(id: number) {
    setBusy(true);
    setError("");
    try { setReceipt(await api<StockReceipt>("/admin/stock-receipts/" + id)); }
    catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  return (
    <section className="dashboard-section">
      <h2>Phiếu nhập kho</h2>
      <p>Mỗi phiếu nhập gồm các sản phẩm của một nhà cung cấp, mỗi sản phẩm thuộc một lô. Nếu cùng sản phẩm có nhiều lô, lập phiếu riêng cho từng lô. <Link className="textlink" href="/admin?create=1">Thêm sản phẩm mới</Link></p>
      {error && <p className="error" role="alert">{error} <button className="chip" onClick={() => {
        setError(""); setRevision(value => value + 1);
      }}>Tải lại danh sách</button></p>}
      {notice && <p role="status">{notice}</p>}
      <form className="dashboard-form" onSubmit={save}>
        <label>Nhà cung cấp
          <select required value={supplierId} disabled={busy || !suppliers?.length} onChange={event => {
            setSupplierId(event.target.value);
            setLines([newLine(nextLine.current++)]);
          }}>
            <option value="">{suppliers ? "Chọn nhà cung cấp" : "Đang tải nhà cung cấp…"}</option>
            {suppliers?.map(supplier => <option key={supplier.id} value={supplier.id}>{supplier.name}</option>)}
          </select>
        </label>
        {supplierId && !supplierProducts.length && <p role="status">Nhà cung cấp này chưa có sản phẩm.</p>}
        {supplierProducts.length > 0 && (
          <>
            {lines.map((line, index) => (
              <div className="dashboard-stock-line" key={line.key}>
                <ProductPicker index={index + 1} disabled={busy} value={line.productId}
                  products={supplierProducts.filter(p => !lines.some(other => other.key !== line.key && other.productId === String(p.id)))}
                  onChange={productId => editLine(line.key, { productId })} />
                <label>Số lượng<input type="number" min={1} max={1000000} required value={line.quantity} disabled={busy}
                  onChange={event => editLine(line.key, { quantity: event.target.value })} /></label>
                <div className="dashboard-stock-lot">
                  <label>Mã lô<input maxLength={80} required value={line.code} disabled={busy}
                    onChange={event => editLine(line.key, { code: event.target.value })} /></label>
                  <label>Ngày sản xuất<input type="date" max={today()} required value={line.made} disabled={busy}
                    onChange={event => editLine(line.key, { made: event.target.value })} /></label>
                  <label>Hạn sử dụng<input type="date" min={today()} required value={line.expiry} disabled={busy}
                    onChange={event => editLine(line.key, { expiry: event.target.value })} /></label>
                </div>
                <button type="button" className="chip" aria-label={"Bỏ sản phẩm " + (index + 1)} disabled={busy || lines.length === 1}
                  onClick={() => setLines(current => current.filter(item => item.key !== line.key))}>Bỏ dòng</button>
              </div>
            ))}
            <button type="button" className="chip" disabled={busy || lines.length >= Math.min(200, supplierProducts.length)}
              onClick={() => setLines(current => [...current, newLine(nextLine.current++)])}>+ Thêm dòng</button>
          </>
        )}
        <label>Ghi chú phiếu nhập<input value={note} maxLength={500} disabled={busy} onChange={event => setNote(event.target.value)} /></label>
        <button className="primary" disabled={busy || !ready}>
          {busy ? "Đang xử lý…" : "Ghi phiếu nhập"}
        </button>
      </form>
      {receipt && (
        <div className="dashboard-detail" aria-label={"Chi tiết phiếu " + receipt.summary.id}>
          <div className="dashboard-toolbar">
            <h3 ref={receiptHeading} tabIndex={-1}>Phiếu #{receipt.summary.id}</h3>
            <button className="chip" type="button" onClick={() => setReceipt(undefined)}>Đóng chi tiết</button>
          </div>
          {receipt.summary.supplierName && <p>Nhà cung cấp {receipt.summary.supplierName}</p>}
          {receipt.summary.note && <p>{receipt.summary.note}</p>}
          {items.control}
          <DashboardTable label="Sản phẩm trong phiếu" columns={["SKU", "Sản phẩm", "Số lượng", "Mã lô", "Ngày sản xuất", "Hạn sử dụng"]}>
            {items.rows?.map(item => (
              <tr key={item.productId}><th scope="row">{item.sku}</th><td>{item.productName}</td><td className="dashboard-number">{item.quantity}</td>
                <td>{item.code ?? "—"}</td><td>{day(item.made)}</td><td>{day(item.expiry)}</td></tr>
            ))}
          </DashboardTable>
        </div>
      )}
      <h3>Lịch sử nhập kho</h3>
      {advanced.control}
      {!advanced.active && !history && !error && <p role="status">Đang tải phiếu nhập…</p>}
      {historyRows && (
        <DashboardTable label="Lịch sử nhập kho" columns={["Phiếu", "Ngày lập", "Nhà cung cấp", "Nguồn", "Số dòng / số lượng", "Người lập", "Thao tác"]} wide>
          {historyRows.map(row => (
            <tr key={row.id}>
              <th scope="row">#{row.id}</th><td>{dateFormat.format(new Date(row.createdAt))}</td>
              <td>{row.supplierName ?? "—"}</td>
              <td>{row.source === "CSV" ? "CSV" : "Thủ công"}</td><td>{row.lineCount} / {row.quantity}</td><td>{row.createdBy}</td>
              <td><button type="button" className="chip" disabled={busy} onClick={() => void open(row.id)}>Xem phiếu</button></td>
            </tr>
          ))}
          {!advanced.active && !historyRows.length && <tr><td colSpan={7}>Chưa có phiếu nhập ở trang này.</td></tr>}
        </DashboardTable>
      )}
      {advanced.active ? advanced.pager : <DashboardPager label="Phân trang phiếu nhập" page={page} more={(history?.length ?? 0) > PAGE_SIZE}
        busy={!history || busy} onPage={setPage} />}
    </section>
  );
}
