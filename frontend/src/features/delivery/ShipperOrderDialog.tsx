"use client";

import { useEffect, useId, useRef, type ReactNode } from "react";

export function ShipperOrderDialog({ orderId, busy, onClose, children }: {
  orderId: number;
  busy: boolean;
  onClose: () => void;
  children: ReactNode;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const titleId = useId();

  useEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);

  function close() {
    dialog.current?.close();
    onClose();
  }

  return (
    <dialog ref={dialog} className="shipper-order-dialog" aria-labelledby={titleId}
      onCancel={event => {
        event.preventDefault();
        if (!busy) close();
      }}>
      <header className="shipper-order-dialog-header">
        <h2 id={titleId}>Đơn #{orderId}</h2>
        <button className="delivery-secondary" type="button" disabled={busy} onClick={close}>Đóng</button>
      </header>
      <div className="shipper-order-dialog-content">{children}</div>
    </dialog>
  );
}
