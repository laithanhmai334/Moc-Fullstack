"use client";

import { Fragment, useEffect, useRef, useState, type FormEvent } from "react";
import { ExchangeProgress } from "./ReturnProgress";
import { ReturnPickupDate } from "./ReturnPickupDate";
import { ReplacementEta } from "./ReplacementEta";
import { ExchangeItems } from "./ExchangeItems";
import { OrderItemImage } from "@/features/orders/OrderItems";
import { ShippingLabelDownload } from "@/features/delivery/ShippingLabelDownload";
import { productImages } from "@/components/catalog/productImages";
import { api, message, money } from "@/lib/api";
import type { Exchange, ExchangeContact, ExchangeRequest, ExchangeRequestItem, ExchangeState, ExchangeStatus, Product, ProductPage } from "@/types";

export const exchangeLabels: Record<ExchangeStatus, string> = {
  REQUESTED: "Chờ duyệt", APPROVED: "Đã duyệt", REJECTED: "Đã từ chối", COMPLETED: "Đã đổi hàng", CANCELLED: "Đã hủy",
};

const exchangeStatusTone: Partial<Record<ExchangeStatus, string>> = {
  APPROVED: "success",
  COMPLETED: "success",
  CANCELLED: "danger",
  REJECTED: "danger",
};

export function ExchangeStatusLabel({ status, badge = false }: { status: ExchangeStatus; badge?: boolean }) {
  const tone = exchangeStatusTone[status];
  if (tone) return <span className={`badge exchange-status exchange-status-${tone}`}>{exchangeLabels[status]}</span>;
  return badge ? <span className="badge">{exchangeLabels[status]}</span> : exchangeLabels[status];
}

export function ExchangeEvidence({ request, admin = false }: { request: Exchange; admin?: boolean }) {
  if (!request.evidence.length) return null;
  const path = "/api" + (admin ? "/admin" : "") + "/exchanges/" + request.id + "/evidence/";
  return (
    <ul className="exchange-evidence" aria-label="Minh chứng đổi hàng">
      {request.evidence.map((file, index) => (
        <li key={file.id}><a className="chip" href={path + file.id}>
          <span aria-hidden="true">↓</span>
          Tải {file.mediaType.startsWith("image/") ? "ảnh" : "video"} {index + 1}
        </a></li>
      ))}
    </ul>
  );
}

export function ExchangeContactDetails({ contact }: { contact: ExchangeContact }) {
  return (
    <div className="exchange-contact-details">
      <strong>Thông tin lấy và giao hàng</strong>
      <p>{contact.recipient} · <a href={`tel:${contact.phone}`}>{contact.phone}</a></p>
      <p>{contact.address}</p>
    </div>
  );
}

const emptyContact: ExchangeContact = { recipient: "", phone: "", address: "" };

export function ExchangePanel({ orderId, onRefresh }: { orderId: number; onRefresh: () => void }) {
  const path = "/orders/" + orderId + "/exchanges";
  const [state, setState] = useState<ExchangeState>();
  const [revision, setRevision] = useState(0);
  const [open, setOpen] = useState(false);
  const [quantity, setQuantity] = useState<Record<string, string>>({});
  const [replacement, setReplacement] = useState<Record<string, number[]>>({});
  const [combine, setCombine] = useState(false);
  const [firstReturn, setFirstReturn] = useState("");
  const [secondReturn, setSecondReturn] = useState("");
  const [combinedProductId, setCombinedProductId] = useState<number>();
  const [catalogImages, setCatalogImages] = useState<Record<number, Pick<Product, "sku" | "imageUrl">>>({});
  const [reason, setReason] = useState("");
  const [contact, setContact] = useState(emptyContact);
  const [loadingContact, setLoadingContact] = useState(false);
  const [contactStatus, setContactStatus] = useState("");
  const [contactError, setContactError] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const key = useRef<{ selection: string; id: string } | null>(null);

  function refreshStatus() {
    setRevision(value => value + 1);
    onRefresh();
  }

  useEffect(() => {
    const request = new AbortController();
    void api<ExchangeState>(path, { signal: request.signal }).then(value => {
      if (!request.signal.aborted) { setState(value); setError(""); }
    }).catch(error => { if (!request.signal.aborted) setError(message(error)); });
    return () => request.abort();
  }, [path, revision]);

  const deadline = (state?.eligibleItems ?? []).reduce<string | undefined>((earliest, item) => {
    const date = item.exchangeDeadline;
    return date && (!earliest || Date.parse(date) < Date.parse(earliest)) ? date : earliest;
  }, state?.exchangeDeadline ?? undefined);
  const expired = state?.exchangeExpired;
  const blockedByRejection = state?.requests.some(request => request.status === "REJECTED") ?? false;
  useEffect(() => {
    if (!deadline || expired || busy || blockedByRejection) return;
    const delay = Date.parse(deadline) - Date.now();
    if (!Number.isFinite(delay)) return;
    const timer = setTimeout(() => setRevision(value => value + 1),
      Math.min(2_147_483_647, Math.max(0, delay) + 250));
    return () => clearTimeout(timer);
  }, [deadline, expired, busy, blockedByRejection]);

  const windowMinutes = state?.exchangeWindowMinutes;
  const windowLabel = windowMinutes ? `${windowMinutes} phút`
    : state?.exchangeWindowDays ? `${state.exchangeWindowDays} ngày` : null;
  const hasReplacementDelivery = state?.requests.some(request => request.status === "COMPLETED");
  const formatDeadline = (value: string) => new Date(value).toLocaleString("vi-VN", {
    timeZone: "Asia/Ho_Chi_Minh", dateStyle: "short", timeStyle: windowMinutes ? "medium" : "short",
  });

  const replacements = state?.replacements;
  useEffect(() => {
    if (!open || !replacements) return;
    const missing = new Set(replacements
      .filter(product => !product.imageUrl && !(product.sku && productImages[product.sku]))
      .map(product => product.id));
    if (!missing.size) return;
    const request = new AbortController();
    async function loadImages() {
      const size = 100;
      for (let page = 0; missing.size; page++) {
        const result = await api<ProductPage<Pick<Product, "id" | "sku" | "imageUrl">>>(
          `/products?cards=true&size=${size}&page=${page}`, { signal: request.signal },
        );
        if (request.signal.aborted) return;
        const images = Object.fromEntries(result.items.filter(product => missing.delete(product.id))
          .map(({ id, sku, imageUrl }) => [id, { sku, imageUrl }]));
        setCatalogImages(current => ({ ...current, ...images }));
        if (!result.items.length || (page + 1) * size >= result.total) break;
      }
    }
    void loadImages().catch(() => {});
    return () => request.abort();
  }, [open, replacements]);

  const items = (state?.eligibleItems ?? []).map(item => {
    const itemKey = `${item.sourceExchangeId ?? "order"}:${item.productId}`;
    const options = replacements?.filter(product => item.unitPrice != null && product.price <= item.unitPrice);
    const selectedIds = replacement[itemKey] ?? [];
    const selected = options?.filter(product => selectedIds.includes(product.id)) ?? [];
    return {
      ...item, itemKey, options, selectedIds, selected,
      count: Number(quantity[itemKey] ?? 0),
      selectedPrice: selected.reduce((total, product) => total + product.price, 0),
    };
  });

  const individualSelection = items.filter(item => item.count > 0).map(item => ({
    productId: item.productId,
    sourceExchangeId: item.sourceExchangeId ?? undefined,
    quantity: item.count,
    replacementProductId: item.selectedIds[0],
    secondReplacementProductId: item.selectedIds[1],
  }));
  const missingIndividualReplacement = items.some(item => item.count > 0 && item.options &&
    (!item.selected.length || item.selected.length !== item.selectedIds.length ||
      item.selectedPrice > (item.unitPrice ?? 0) || item.selected.some(product => product.stock < item.count)));

  const pricedItems = items.filter(item => item.unitPrice != null);
  const eligibleUnitCount = pricedItems.reduce((total, item) => total + item.quantity, 0);
  const canCombine = !!replacements && eligibleUnitCount >= 2;
  const combining = combine && canCombine;
  const automaticReturns = combining && (pricedItems.length === 1 || eligibleUnitCount === 2);
  const firstItem = automaticReturns ? pricedItems[0] : pricedItems.find(item => item.itemKey === firstReturn);
  const secondChoices = pricedItems.filter(item => item !== firstItem || item.quantity >= 2);
  const secondItem = automaticReturns ? secondChoices[0] : secondChoices.find(item => item.itemKey === secondReturn);
  const combinedSelection: ExchangeRequestItem[] = [];
  if (firstItem && secondItem) {
    for (const item of (firstItem === secondItem ? [firstItem] : [firstItem, secondItem])) {
      combinedSelection.push({
        productId: item.productId,
        sourceExchangeId: item.sourceExchangeId ?? undefined,
        quantity: firstItem === secondItem ? 2 : 1,
      });
    }
  }
  const combinedBudget = (firstItem?.unitPrice ?? 0) + (secondItem?.unitPrice ?? 0);
  const combinedOptions = combinedSelection.length
    ? replacements?.filter(product => product.stock > 0 && product.price <= combinedBudget) ?? []
    : [];
  const selection = combining ? combinedSelection : individualSelection;
  const missingReplacement = combining
    ? !combinedOptions.some(product => product.id === combinedProductId)
    : missingIndividualReplacement;

  function updateContact(field: keyof ExchangeContact, value: string) {
    setContact(current => ({ ...current, [field]: value }));
    setContactStatus("");
    setContactError("");
  }

  async function useSavedContact() {
    if (loadingContact || busy) return;
    setLoadingContact(true);
    setContactStatus("");
    setContactError("");
    try {
      const saved = await api<ExchangeContact | undefined>("/checkout/shipping");
      if (saved) {
        setContact({ recipient: saved.recipient, phone: saved.phone, address: saved.address });
        setContactStatus("Đã điền thông tin đã lưu. Bạn có thể chỉnh sửa trước khi gửi.");
      } else setContactStatus("Bạn chưa lưu thông tin giao hàng.");
    } catch (error) {
      setContactError(message(error));
    } finally {
      setLoadingContact(false);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selection.length || missingReplacement || busy || loadingContact || blockedByRejection) return;
    const contactDetails = { recipient: contact.recipient.trim(), phone: contact.phone.trim(), address: contact.address.trim() };
    if (!contactDetails.recipient || !/^[+0-9 ()-]{9,20}$/.test(contactDetails.phone) || contactDetails.address.length < 10) {
      setContactError("Vui lòng nhập tên, số điện thoại hợp lệ và địa chỉ ít nhất 10 ký tự.");
      return;
    }
    const data = new FormData(event.currentTarget);
    const video = data.get("video") as File | null;
    const images = data.getAll("images").filter((item): item is File => item instanceof File && item.size > 0);
    if (!video?.size || video.size > 20 * 1024 * 1024 || images.length > 3 || images.some(file => file.size > 3 * 1024 * 1024)) {
      setError("Cần một video tối đa 20 MB. Tối đa 3 ảnh, mỗi ảnh tối đa 3 MB.");
      return;
    }
    const input: ExchangeRequest = {
      items: selection,
      combinedReplacementProductId: combining ? combinedProductId : undefined,
      reason: reason.trim(),
      contact: contactDetails,
    };
    const fingerprint = JSON.stringify(input);
    if (key.current?.selection !== fingerprint) key.current = { selection: fingerprint, id: crypto.randomUUID() };
    const body = new FormData();
    body.append("request", new Blob([JSON.stringify({ ...input, requestKey: key.current.id })], { type: "application/json" }));
    body.append("files", video);
    for (const image of images) body.append("files", image);
    setBusy(true);
    setError("");
    try {
      setState(await api<ExchangeState>(path, { method: "POST", body }));
      setNotice("Mộc đã nhận yêu cầu đổi hàng.");
      setOpen(false);
      setReason("");
      setContact(emptyContact);
      setContactStatus("");
      setQuantity({});
      setReplacement({});
      setCombine(false);
      setFirstReturn("");
      setSecondReturn("");
      setCombinedProductId(undefined);
      key.current = null;
    } catch (e) { setError(message(e)); }
    finally { setBusy(false); }
  }

  async function cancel(request: Exchange) {
    if (busy || !window.confirm("Hủy yêu cầu đổi hàng này?")) return;
    setBusy(true);
    setError("");
    setNotice("");
    try {
      setState(await api<ExchangeState>(`${path}/${request.id}/cancel`, { method: "POST" }));
      setNotice("Đã hủy yêu cầu đổi hàng.");
    } catch (error) {
      setError(message(error));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="exchange-panel" aria-label="Đổi trả hàng">
      <h3>Đổi trả hàng</h3>
      {windowLabel && !blockedByRejection && (
        <p className="exchange-deadline-notice">
          Mỗi sản phẩm có <strong>{windowLabel} để đổi trả kể từ lúc nhận</strong>, kể cả hàng thay thế.
        </p>
      )}
      {state?.exchangeDeadline && !blockedByRejection && (
        <p>
          {state.exchangeExpired ? "Đã hết hạn đổi trả: " : hasReplacementDelivery ? "Hạn đổi trả muộn nhất: " : "Gửi yêu cầu trước "}
          <time dateTime={state.exchangeDeadline}>{formatDeadline(state.exchangeDeadline)}</time>
        </p>
      )}
      {error && <p role="alert" className="error">{error} <button className="exchange-button" type="button" onClick={refreshStatus}>Tải lại</button></p>}
      {notice && <p role="status">{notice}</p>}
      {!state && !error && <p role="status">Đang kiểm tra điều kiện đổi hàng…</p>}
      {state?.requests.map(request => (
        <Fragment key={request.id}>
          <details>
            <summary>Yêu cầu #{request.id} · <ExchangeStatusLabel status={request.status} /></summary>
            <ExchangeProgress request={request} />
            {request.status === "APPROVED" && !request.returnPickedUpAt && <ReturnPickupDate date={request.returnPickupDate} customer />}
            {request.status === "APPROVED" && !request.returnPickedUpAt && request.returnShipperName &&
              <p><strong>Shipper lấy hàng trả</strong> · {request.returnShipperName}</p>}
            {request.status === "APPROVED" && request.replacementSchedule && <>
              <p><strong>Shipper giao hàng thay thế</strong> · {request.replacementSchedule.shipperName}</p>
              <ReplacementEta {...request.replacementSchedule} />
              {request.replacementSchedule.revisionReason && <p>Lý do đổi lịch · {request.replacementSchedule.revisionReason}</p>}
            </>}
            <p>{request.reason}</p>
            {request.contact && <ExchangeContactDetails contact={request.contact} />}
            <ExchangeItems lines={request.lines} />
            {request.decisionNote && request.status !== "REJECTED" && <p>{request.decisionNote}</p>}
            {request.completionNote && <p>{request.completionNote}</p>}
            <ExchangeEvidence request={request} />
            <div className="exchange-actions">
              {(request.status === "APPROVED" || request.status === "COMPLETED") && (
                <ShippingLabelDownload className="exchange-button exchange-label-download"
                  path={`/exchanges/${request.id}/return-label`} filename={`MV-TR-${request.id}.pdf`}
                  label="Tải mã vận đơn trả hàng (PDF)" />
              )}
              {(request.status === "REQUESTED" || request.status === "APPROVED") && !request.returnPickedUpAt && (
                <button className="exchange-button exchange-button-danger" type="button" disabled={busy} onClick={() => void cancel(request)}>
                  Hủy yêu cầu đổi hàng
                </button>
              )}
            </div>
          </details>
          {request.status === "REJECTED" && request.decisionNote && (
            <div className="exchange-rejection-note" role="status">
              <strong>Lý do từ chối yêu cầu #{request.id}</strong>
              <p>{request.decisionNote}</p>
              {request.rejectedReturnStatus === "AWAITING_RETURN_TO_CUSTOMER" && <p>Mộc đang xử lý trả lại hàng gốc.</p>}
              {request.rejectedReturnStatus === "RETURNED_TO_CUSTOMER" && <p>Mộc đã ghi nhận khách nhận lại hàng gốc.</p>}
            </div>
          )}
        </Fragment>
      ))}
      {state?.requests.some(request => request.status === "REQUESTED" || request.status === "APPROVED") && (
        <button className="exchange-button" type="button" disabled={busy} onClick={refreshStatus}>Cập nhật trạng thái đổi hàng</button>
      )}
      {state?.eligibleItems.length === 0 && !state.exchangeExpired && !state.requests.length && <p>Đơn hàng hiện chưa đủ điều kiện đổi.</p>}
      {blockedByRejection && <p>Đơn hàng này không thể gửi thêm yêu cầu đổi trả.</p>}
      {!blockedByRejection && !!state?.eligibleItems.length && !open && <button className="exchange-button exchange-button-primary" type="button" disabled={busy} onClick={() => setOpen(true)}>Yêu cầu đổi trả hàng</button>}
      {!blockedByRejection && open && !!state?.eligibleItems.length && (
        <form onSubmit={submit}>
          <fieldset className="exchange-contact" disabled={busy || loadingContact}>
            <legend>Thông tin lấy và giao hàng</legend>
            <button className="exchange-button" type="button" onClick={() => void useSavedContact()}>
              {loadingContact ? "Đang tải thông tin…" : "Dùng thông tin đã lưu"}
            </button>
            {contactStatus && <p role="status">{contactStatus}</p>}
            {contactError && <p className="error" role="alert">{contactError}</p>}
            <label>Họ và tên<input name="recipient" autoComplete="name" required maxLength={100} value={contact.recipient}
              onChange={event => updateContact("recipient", event.target.value)} /></label>
            <label>Số điện thoại<input name="phone" type="tel" autoComplete="tel" required minLength={9} maxLength={20} value={contact.phone}
              onChange={event => updateContact("phone", event.target.value)} /></label>
            <label>Địa chỉ<textarea name="address" autoComplete="street-address" required minLength={10} maxLength={500} value={contact.address}
              onChange={event => updateContact("address", event.target.value)} /></label>
          </fieldset>
          {canCombine && (
            <label>Cách đổi hàng
              <select value={combining ? "combined" : "individual"} disabled={busy}
                onChange={event => setCombine(event.target.value === "combined")}>
                <option value="individual">Đổi theo từng sản phẩm</option>
                <option value="combined">Gộp 2 sản phẩm để đổi 1 sản phẩm</option>
              </select>
            </label>
          )}
          {combining ? (
            <div className="exchange-choices">
              {automaticReturns && firstItem && secondItem ? (
                <p><strong>Hàng trả lại</strong> · {firstItem === secondItem
                  ? `2 × ${firstItem.productName}`
                  : `${firstItem.productName} + ${secondItem.productName}`}</p>
              ) : <fieldset className="exchange-product-picker" disabled={busy}>
                <legend>Chọn 2 sản phẩm trả lại</legend>
                <label>Sản phẩm trả thứ nhất
                  <select required value={firstItem?.itemKey ?? ""} onChange={event => {
                    setFirstReturn(event.target.value);
                    setSecondReturn("");
                    setCombinedProductId(undefined);
                  }}>
                    <option value="">Chọn sản phẩm</option>
                    {pricedItems.map(item => (
                      <option key={item.itemKey} value={item.itemKey}>
                        {item.productName} · {money(item.unitPrice ?? 0)}
                        {hasReplacementDelivery && (item.sourceExchangeId ? ` · Yêu cầu #${item.sourceExchangeId}` : " · Đơn gốc")}
                      </option>
                    ))}
                  </select>
                </label>
                <label>Sản phẩm trả thứ hai
                  <select required disabled={!firstItem} value={secondItem?.itemKey ?? ""} onChange={event => {
                    setSecondReturn(event.target.value);
                    setCombinedProductId(undefined);
                  }}>
                    <option value="">Chọn sản phẩm</option>
                    {secondChoices.map(item => (
                      <option key={item.itemKey} value={item.itemKey}>
                        {item.productName} · {money(item.unitPrice ?? 0)}
                        {hasReplacementDelivery && (item.sourceExchangeId ? ` · Yêu cầu #${item.sourceExchangeId}` : " · Đơn gốc")}
                      </option>
                    ))}
                  </select>
                </label>
              </fieldset>}
              {!!combinedSelection.length && (
                <div className="exchange-choice">
                  <fieldset className="exchange-product-picker" disabled={busy}>
                    <legend>Sản phẩm thay thế</legend>
                    <p role="status">Giá tối đa khi đổi gộp <strong>{money(combinedBudget)}</strong></p>
                    {!combinedOptions.length && <p>Hiện chưa có sản phẩm thay thế trong mức giá này.</p>}
                    <div className="exchange-product-list">
                      {combinedOptions.map(product => (
                        <label key={product.id} className="exchange-product-option">
                          <input type="radio" name="combinedReplacement" checked={combinedProductId === product.id}
                            onChange={() => setCombinedProductId(product.id)} />
                          <OrderItemImage item={catalogImages[product.id] ?? product} />
                          <span><strong>{product.name}</strong><small>{money(product.price)}</small></span>
                        </label>
                      ))}
                    </div>
                  </fieldset>
                </div>
              )}
            </div>
          ) : <div className="exchange-choices">
            {items.map(item => (
              <div className="exchange-choice" key={item.itemKey}>
                {hasReplacementDelivery && item.exchangeDeadline && (
                  <p>{item.productName} · {item.sourceExchangeId ? `Hàng thay thế từ yêu cầu #${item.sourceExchangeId}` : "Đơn gốc"}
                    {" · Đổi trước "}<time dateTime={item.exchangeDeadline}>{formatDeadline(item.exchangeDeadline)}</time></p>
                )}
                {item.options?.length === 0 && <small>Hiện chưa có sản phẩm đổi phù hợp.</small>}
                {!!item.options?.length && (
                  <fieldset className="exchange-product-picker">
                    <legend>Sản phẩm đổi cho {item.productName} · tối đa {money(item.unitPrice ?? 0)}</legend>
                    <small>Chọn tối đa 2 sản phẩm. Tổng đã chọn {money(item.selectedPrice)}.</small>
                    <div className="exchange-product-list">
                      {item.options.map(product => {
                        const checked = item.selectedIds.includes(product.id);
                        const outOfStock = product.stock < item.count;
                        const overBudget = item.selectedPrice + product.price > (item.unitPrice ?? 0);
                        return (
                          <label key={product.id} className="exchange-product-option">
                            <input type="checkbox" checked={checked}
                              disabled={busy || (!checked && (outOfStock || overBudget || item.selectedIds.length >= 2))}
                              onChange={() => {
                                const ids = checked ? item.selectedIds.filter(id => id !== product.id)
                                  : [...item.selectedIds, product.id];
                                setReplacement(current => ({ ...current, [item.itemKey]: ids }));
                                if (!ids.length || item.count === 0)
                                  setQuantity(current => ({ ...current, [item.itemKey]: ids.length ? "1" : "0" }));
                              }} />
                            <OrderItemImage item={catalogImages[product.id] ?? product} />
                            <span><strong>{product.name}</strong><small>{money(product.price)}
                              {outOfStock ? " · Không đủ hàng" : !checked && overBudget ? " · Vượt mức giá đổi" : ""}</small></span>
                          </label>
                        );
                      })}
                    </div>
                  </fieldset>
                )}
                {(item.quantity > 1 || !item.options) && (
                  <label>{item.options ? "Số lượng đổi" : item.productName}
                    <input type="number" min={0} max={item.quantity} value={quantity[item.itemKey] ?? "0"}
                      disabled={busy || item.options?.length === 0}
                      onChange={event => {
                        const value = event.target.value;
                        setQuantity(current => ({ ...current, [item.itemKey]: value }));
                        if (!Number(value)) setReplacement(current => ({ ...current, [item.itemKey]: [] }));
                      }} />
                  </label>
                )}
              </div>
            ))}
          </div>}
          <label>
            <span>
              Lý do đổi hàng <span className="exchange-required-mark" aria-hidden="true">*</span>
            </span>
            <textarea required maxLength={1000} value={reason} disabled={busy} onChange={event => setReason(event.target.value)} />
          </label>
          <label>Video mở hộp<input name="video" type="file" accept=".mp4,.webm" required disabled={busy}
            aria-describedby={"exchange-guide-" + orderId} /></label>
          <p id={"exchange-guide-" + orderId}>Quay liền mạch từ lúc kiện hàng còn nguyên niêm phong đến khi mở hộp. MP4 hoặc WebM, tối đa 20 MB.</p>
          <label>Ảnh bổ sung<input name="images" type="file" multiple accept=".jpg,.jpeg,.png" disabled={busy} /></label>
          <small>Tối đa 3 ảnh JPG/PNG, mỗi ảnh tối đa 3 MB.</small>
          <p>Mộc sẽ hướng dẫn gửi lại hàng sau khi duyệt yêu cầu đổi.</p>
          <div className="exchange-actions">
            <button className="exchange-button exchange-button-primary" disabled={busy || loadingContact || !selection.length || missingReplacement || !reason.trim()}>{busy ? "Đang gửi…" : "Gửi yêu cầu"}</button>
            <button className="exchange-button" type="button" disabled={busy || loadingContact} onClick={() => setOpen(false)}>Đóng</button>
          </div>
        </form>
      )}
    </section>
  );
}
