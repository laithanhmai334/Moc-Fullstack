"use client";

import { Fragment, useEffect, useRef, useState } from "react";
import { ApiError, api, json, message } from "@/lib/api";
import { DashboardTable } from "@/components/layout/DashboardTable";

import { useLocalTableFilter, usePagedTableFilter } from "./TableFilter";
import type { FilterField } from "./table-filter";

import { DraftEditForm, type DraftPatch } from "./DraftEditForm";

type PreviewRow = {
  line: number;
  name: string;
  valid: boolean;
  errors: string[];
  warnings: string[];
};
type Preview = {
  batchId: string;
  totalRows: number;
  validRows: number;
  invalidRows: number;
  expiresAt: string;
  rows: PreviewRow[];
};
type Receipt = {
  batchId: string;
  createdDrafts: number;
  skippedExisting: number;
  skippedInvalid: number;
};
type Draft = {
  id: number;
  status: string;
  payload: {
    [key: string]: unknown;
    name?: string;
    brand?: string;
    category_source?: string;
    warnings?: string[];
  };
};
type DraftPage = { items: Draft[]; total: number; page: number; size: number };

const draftPath = "/admin/catalog-imports/items";
const draftPageSize = 20;
const previewFields: FilterField<PreviewRow>[] = [
  ["Số dòng", "number", row => row.line],
  ["Sản phẩm", "text", row => row.name],
  ["Kết quả", "choice", row => row.valid, { true: "Hợp lệ", false: "Lỗi" }],
  ["Lỗi", "text", row => row.errors],
  ["Cảnh báo", "text", row => row.warnings],
];
const draftFields: FilterField<Draft>[] = [
  ["ID", "number", row => row.id],
  ["Thương hiệu", "text", row => row.payload.brand],
  ["Tên sản phẩm", "text", row => row.payload.name],
  ["Nhóm nguồn", "text", row => row.payload.category_source],
  ["Trạng thái", "text", row => row.status],
];

async function loadDraftFilterPage(path: string, page: number, _cursor: string | undefined, signal: AbortSignal) {
  const result = await api<DraftPage>(`${path}?page=${page}&size=100`, { signal });
  return {
    rows: result.items,
    next: (page + 1) * result.size < result.total ? String(page + 1) : undefined,
  };
}

export function CatalogImportPanel({
  onPublished,
}: { onPublished?: () => void } = {}) {
  const operation = useRef(false);
  const [draftUploading, setDraftUploading] = useState(false);
  const [selected, setSelected] = useState<Set<number>>(new Set());
  const [bulkErrors, setBulkErrors] = useState<
    { id: number; reason: string }[]
  >([]);
  const [progress, setProgress] = useState<{
    done: number;
    total: number;
  } | null>(null);
  const [editing, setEditing] = useState<Draft | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<Preview | null>(null);
  const [receipt, setReceipt] = useState<Receipt | null>(null);
  const [publishActive, setPublishActive] = useState(false);
  const [notice, setNotice] = useState("");
  const [drafts, setDrafts] = useState<DraftPage | null>(null);
  const [page, setPage] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const locked = busy || draftUploading;
  const [draftRevision, setDraftRevision] = useState(0);
  const draftFilter = usePagedTableFilter("bản nháp", draftFields, draftPath, loadDraftFilterPage, draftRevision, draftPageSize);
  const draftRows = draftFilter.active ? draftFilter.rows : drafts?.items;
  const previewFilter = useLocalTableFilter("xem trước dữ liệu nhập", previewFields, preview?.rows);

  async function loadDrafts(targetPage: number) {
    setDraftRevision(value => value + 1);
    const result = await api<DraftPage>(
      `/admin/catalog-imports/items?page=${targetPage}&size=20`,
    );
    const lastPage = Math.max(0, Math.ceil(result.total / 20) - 1);
    if (targetPage > lastPage) {
      setPage(lastPage);
      return;
    }
    setDrafts(result);
  }

  useEffect(() => {
    let active = true;
    api<DraftPage>(`/admin/catalog-imports/items?page=${page}&size=20`)
      .then((result) => {
        if (active) setDrafts(result);
      })
      .catch((err) => {
        if (active) setError(message(err));
      });
    return () => {
      active = false;
    };
  }, [page]);

  async function upload() {
    if (!file) return;
    setBusy(true);
    setError("");
    setPreview(null);
    setReceipt(null);

    try {
      if (file.size > 10 * 1024 * 1024) throw new Error("File tối đa 10 MiB");
      const csrf = await api<{ token: string }>("/auth/csrf");
      const body = new FormData();
      body.append("file", file);
      // Do not use json() or set Content-Type: the browser supplies the multipart boundary.
      const response = await fetch(
        file.name.toLowerCase().endsWith(".csv")
          ? "/api/admin/catalog-imports/preview-csv"
          : "/api/admin/catalog-imports/preview",
        {
          method: "POST",
          credentials: "same-origin",
          headers: { "X-XSRF-TOKEN": csrf.token },
          body,
        },
      );
      const result = await response.json().catch(() => ({
        message:
          "Không đọc được phản hồi tải file. Kiểm tra backend và giới hạn upload.",
      }));
      if (!response.ok)
        throw new Error(result.message || "Không tải được file");
      setPreview(result);
    } catch (err) {
      setError(message(err));
    } finally {
      setBusy(false);
    }
  }

  async function confirm() {
    if (!preview) return;
    setBusy(true);
    setError("");
    try {
      const result = await api<Receipt>(
        `/admin/catalog-imports/batches/${preview.batchId}/confirm`,
        json("POST", { skipInvalidRows: false }),
      );
      setReceipt(result);
      if (page === 0) await loadDrafts(0);
      else {
        setPage(0);
        setDraftRevision(value => value + 1);
      }
    } catch (err) {
      setError(message(err));
    } finally {
      setBusy(false);
    }
  }

  function toggleDraft(id: number) {
    setSelected((current) => {
      const next = new Set(current);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  async function selectAllDrafts() {
    if (operation.current || locked) return;
    if (draftFilter.filtering) {
      const matches = draftFilter.matchingRows;
      if (!matches) return;
      const ids = new Set(matches.filter(draft => draft.status === "DRAFT").map(draft => draft.id));
      setSelected(ids);
      setNotice(`Đã chọn ${ids.size} bản nháp phù hợp bộ lọc.`);
      return;
    }
    operation.current = true;
    setBusy(true);
    setError("");
    try {
      const ids = new Set<number>();
      let target = 0;
      while (true) {
        const result = await api<DraftPage>(
          `/admin/catalog-imports/items?page=${target}&size=100`,
        );
        result.items.forEach((item) => {
          if (item.status === "DRAFT") ids.add(item.id);
        });
        if (
          result.items.length === 0 ||
          (result.page + 1) * result.size >= result.total
        )
          break;
        target = result.page + 1;
      }
      setSelected(ids);
      setNotice(`Đã chọn ${ids.size} bản nháp trên tất cả các trang.`);
    } catch (err) {
      setError(message(err));
    } finally {
      operation.current = false;
      setBusy(false);
    }
  }

  async function publishSelected(ids: number[]) {
    if (!ids.length || operation.current || locked) return;
    operation.current = true;
    setBusy(true);
    setError("");
    setNotice("");
    setBulkErrors([]);
    setProgress({ done: 0, total: ids.length });
    const failures: { id: number; reason: string }[] = [];
    const completed = new Set<number>();
    const active = publishActive;
    let created = 0,
      existing = 0;
    try {
      for (const [index, id] of ids.entries()) {
        try {
          const result = await api<{
            productId: number;
            alreadyImported: boolean;
          }>(
            `/admin/catalog-imports/items/${id}/publish`,
            json("POST", { active }),
          );
          completed.add(id);
          if (result.alreadyImported) existing++;
          else created++;
          setSelected((current) => {
            const next = new Set(current);
            next.delete(id);
            return next;
          });
          if (editing?.id === id) setEditing(null);
        } catch (err) {
          failures.push({ id, reason: message(err) });
          setBulkErrors([...failures]);
          // Stop on authentication, permission or network errors; keep unprocessed IDs selected.
          if (
            !(err instanceof ApiError) ||
            err.status === 401 ||
            err.status === 403 ||
            err.status >= 500
          ) {
            setError(
              "Đã dừng xử lý. Kiểm tra phiên đăng nhập/kết nối và lỗi backend trước khi thử lại.",
            );
            setProgress({ done: index + 1, total: ids.length });
            break;
          }
        }
        setProgress({ done: index + 1, total: ids.length });
      }
      const remaining = ids.length - completed.size - failures.length;
      setNotice(
        `Đã tạo ${created} sản phẩm; ${existing} bản đã tạo trước đó; ${failures.length} bản lỗi; ${remaining} bản chưa xử lý.`,
      );
      try {
        await loadDrafts(page);
      } catch (err) {
        setError(`Không tải lại được danh sách: ${message(err)}`);
      }
      if (completed.size) onPublished?.();
    } finally {
      operation.current = false;
      setBusy(false);
    }
  }

  async function publish(id: number) {
    await publishSelected([id]);
  }

  async function saveDraft(patch: DraftPatch) {
    if (!editing || locked) return;
    setBusy(true);
    setError("");
    try {
      await api(
        `/admin/catalog-imports/items/${editing.id}`,
        json("PUT", patch),
      );
      setEditing(null);
      setNotice("Đã lưu bản nháp. Có thể tạo sản phẩm khi đã đủ thông tin.");
      await loadDrafts(page);
    } catch (err) {
      setError(message(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section style={{ marginTop: 40 }}>
      <span className="eyebrow">CATALOG IMPORT</span>
      <h2>Nhập dữ liệu sản phẩm bản nháp</h2>
      <p>Ảnh là tùy chọn khi nhập CSV. Sau khi tạo sản phẩm, chọn <strong>Sửa</strong> trong danh sách sản phẩm để tải ảnh lên.</p>
      <div className="csv-downloads">
        <a
          href="/templates/products.template.csv"
          download
          className="csv-download"
        >
          <span className="csv-download-icon" aria-hidden="true">
            ↓
          </span>
          <span>
            <strong>Tải CSV mẫu trống</strong>
            <small>Điền dữ liệu sản phẩm của bạn</small>
          </span>
          <span className="csv-download-badge">CSV</span>
        </a>
        <a
          href="/templates/products.sample.csv"
          download
          className="csv-download"
        >
          <span className="csv-download-icon" aria-hidden="true">
            ↓
          </span>
          <span>
            <strong>Tải CSV minh họa</strong>
            <small>Có sẵn 2 sản phẩm để tham khảo</small>
          </span>
          <span className="csv-download-badge">CSV</span>
        </a>
      </div>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <label className="import-file">
        File CSV / JSONL UTF-8 (tối đa 10 MiB)
        <input
          type="file"
          accept=".csv,.jsonl,.ndjson"
          disabled={locked}
          onChange={(e) => {
            setFile(e.target.files?.[0] || null);
            setPreview(null);
            setReceipt(null);
            setError("");
          }}
        />
      </label>
      <button
        type="button"
        className="primary"
        disabled={locked || !file}
        onClick={upload}
      >
        {busy ? "Đang xử lý…" : "Tải file & xem trước"}
      </button>
      {preview && (
        <>
          <p>
            Tổng: {preview.totalRows} · Hợp lệ cấu trúc: {preview.validRows} ·
            Lỗi: {preview.invalidRows}
          </p>
          <p className="muted">
            Hợp lệ cấu trúc không có nghĩa dữ liệu sản phẩm đã được xác minh.
            Xác nhận trước {new Date(preview.expiresAt).toLocaleString("vi-VN")}
            .
          </p>
          {previewFilter.control}
          <DashboardTable label="Xem trước dữ liệu nhập" columns={["Dòng", "Sản phẩm", "Kết quả", "Lưu ý"]} wide>
                {previewFilter.rows?.map((row) => (
                  <tr key={row.line}>
                    <td>{row.line}</td>
                    <td>{row.name || "Không đọc được tên"}</td>
                    <td>
                      {row.valid ? "Có thể lưu nháp" : row.errors.join("; ")}
                    </td>
                    <td>
                      <details>
                        <summary>{row.warnings.length} lưu ý</summary>
                        {row.warnings.map((w, i) => (
                          <p key={i}>{w}</p>
                        ))}
                      </details>
                    </td>
                  </tr>
                ))}
          </DashboardTable>
          {preview.invalidRows > 0 && (
            <p role="alert">
              File bị từ chối. Sửa tất cả dòng lỗi rồi tải lại; chưa lưu dữ
              liệu.
            </p>
          )}
          <button
            type="button"
            className="primary"
            disabled={
              locked ||
              !!receipt ||
              preview.validRows === 0 ||
              preview.invalidRows > 0
            }
            onClick={confirm}
          >
            Xác nhận lưu bản nháp
          </button>
        </>
      )}
      {receipt && (
        <p role="status">
          Đã tạo {receipt.createdDrafts} bản nháp; bỏ qua{" "}
          {receipt.skippedExisting} bản đã có và {receipt.skippedInvalid} dòng
          lỗi. Chưa tạo sản phẩm bán hàng.
        </p>
      )}
      {notice && <p role="status">{notice}</p>}
      <h3>Danh sách đã lưu</h3>
      <div className="filters">
        <button
          type="button"
          className="chip"
          disabled={locked || (draftFilter.filtering
            ? !draftFilter.matchingRows?.some(row => row.status === "DRAFT") : !drafts?.total)}
          onClick={selectAllDrafts}
        >
          {draftFilter.filtering ? "Chọn tất cả bản nháp phù hợp" : "Chọn tất cả bản nháp"}
        </button>
        <button
          type="button"
          className="chip"
          disabled={locked || !selected.size}
          onClick={() => setSelected(new Set())}
        >
          Bỏ chọn tất cả
        </button>
        <button
          type="button"
          className="primary"
          disabled={locked || !selected.size}
          onClick={() => {
            void publishSelected([...selected]);
          }}
        >
          Tạo sản phẩm đã chọn ({selected.size})
        </button>
      </div>
      <p className="muted">
        Chọn tất cả áp dụng trên mọi trang trong phạm vi bộ lọc hiện tại và chỉ gồm trạng thái DRAFT.
        Các bản tạo thành công được bỏ chọn; bản lỗi giữ lại để sửa và thử lại.
      </p>
      {progress && (
        <p role="status">
          Đã xử lý {progress.done}/{progress.total} bản nháp.
        </p>
      )}
      {bulkErrors.length > 0 && (
        <div role="alert">
          <p>Các bản chưa tạo được:</p>
          <ul>
            {bulkErrors.map((item) => (
              <li key={item.id}>
                Draft #{item.id}: {item.reason}
              </li>
            ))}
          </ul>
        </div>
      )}
      <label>
        <input
          type="checkbox"
          checked={publishActive}
          disabled={locked}
          onChange={(e) => setPublishActive(e.target.checked)}
        />{" "}
        Hiển thị sản phẩm ở cửa hàng sau khi tạo
      </label>
      {draftFilter.control}
      {!draftRows ? (
        !draftFilter.active && <p>Đang tải danh sách…</p>
      ) : (
        <>
          <DashboardTable label="Danh sách bản nháp" columns={["Chọn", "ID", "Thương hiệu", "Tên", "Nhóm nguồn", "Trạng thái", "Thao tác"]} wide>
                {draftRows.map((draft) => (
                  <Fragment key={draft.id}>
                    <tr>
                      <td>
                        <input
                          type="checkbox"
                          aria-label={`Chọn bản nháp ${draft.id}`}
                          disabled={locked || draft.status !== "DRAFT"}
                          checked={
                            draft.status === "DRAFT" && selected.has(draft.id)
                          }
                          onChange={() => toggleDraft(draft.id)}
                        />
                      </td>
                      <td>{draft.id}</td>
                      <td>{draft.payload.brand}</td>
                      <td>{draft.payload.name}</td>
                      <td>{draft.payload.category_source}</td>
                      <td>{draft.status}</td>
                      <td>
                        {draft.status === "DRAFT" && (
                          <>
                            <button
                              type="button"
                              className="chip"
                              disabled={locked}
                              onClick={() => {
                                setEditing(
                                  editing?.id === draft.id ? null : draft,
                                );
                                setError("");
                              }}
                            >
                              Sửa draft
                            </button>
                            <button
                              type="button"
                              className="chip"
                              disabled={locked}
                              onClick={() => publish(draft.id)}
                            >
                              Tạo sản phẩm
                            </button>
                          </>
                        )}
                      </td>
                    </tr>
                    {editing?.id === draft.id && draft.status === "DRAFT" && (
                      <tr className="product-edit-row draft-edit-row">
                        <td colSpan={7}>
                          <DraftEditForm
                            key={draft.id}
                            draft={editing}
                            busy={busy}
                            onSave={saveDraft}
                            onClose={() => setEditing(null)}
                            onUploading={setDraftUploading}
                          />
                        </td>
                      </tr>
                    )}
                  </Fragment>
                ))}
          </DashboardTable>
          {!draftFilter.active && !drafts?.total && <p>Chưa có bản nháp.</p>}
          {draftFilter.active ? draftFilter.pager : drafts && <div className="pagination">
            <button
              type="button"
              className="chip"
              disabled={locked || page === 0}
              onClick={() => setPage((p) => p - 1)}
            >
              ← Trước
            </button>
            <span>
              Trang {page + 1} / {Math.max(1, Math.ceil(drafts.total / 20))}
            </span>
            <button
              type="button"
              className="chip"
              disabled={locked || (page + 1) * 20 >= drafts.total}
              onClick={() => setPage((p) => p + 1)}
            >
              Sau →
            </button>
          </div>}
        </>
      )}
    </section>
  );
}
