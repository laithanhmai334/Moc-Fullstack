"use client";

import { useRef, useState } from "react";
import { ProductImageFrame } from "./ProductImage";
import { productGallery, type ImageProduct } from "./productImages";

export function ProductGallery({ product }: { product: ImageProduct }) {
  const images = productGallery(product);
  const [selected, setSelected] = useState(0);
  const [zoomed, setZoomed] = useState(false);
  const modal = useRef<HTMLDialogElement>(null);
  const zoomTrigger = useRef<HTMLButtonElement>(null);
  const viewport = useRef<HTMLDivElement>(null);
  const image = images[selected];

  function select(index: number) {
    if (!images.length) return;
    setSelected((index + images.length) % images.length);
    setZoomed(false);
    viewport.current?.scrollTo(0, 0);
  }

  const arrows = images.length > 1 && (
    <>
      <button
        type="button"
        className="product-gallery-arrow previous"
        aria-label="Ảnh trước"
        onClick={() => select(selected - 1)}
      >
        ‹
      </button>
      <button
        type="button"
        className="product-gallery-arrow next"
        aria-label="Ảnh sau"
        onClick={() => select(selected + 1)}
      >
        ›
      </button>
    </>
  );

  const caption = image && (
    <p className="product-gallery-caption" aria-live="polite">
      <span>{image.label}</span>
      {images.length > 1 && (
        <span>
          {selected + 1} / {images.length}
        </span>
      )}
    </p>
  );

  return (
    <section
      className="product-gallery"
      aria-label="Ảnh sản phẩm"
      onKeyDown={(event) => {
        if (
          images.length < 2 ||
          !["ArrowLeft", "ArrowRight"].includes(event.key)
        )
          return;
        if (zoomed && event.target === viewport.current) return;
        event.preventDefault();
        select(selected + (event.key === "ArrowLeft" ? -1 : 1));
      }}
    >
      <div className="product-gallery-stage">
        <ProductImageFrame
          key={image?.src}
          product={product}
          image={image}
          eager
        />
        {image && (
          <button
            type="button"
            ref={zoomTrigger}
            className="product-gallery-open"
            aria-label="Mở ảnh phóng to"
            onClick={() => modal.current?.showModal()}
          >
            <span className="product-gallery-zoom-hint" aria-hidden="true">
              Phóng to ↗
            </span>
          </button>
        )}
        {arrows}
      </div>
      {caption}
      {images.length > 1 && (
        <div
          className="product-gallery-thumbs"
          role="group"
          aria-label="Chọn ảnh sản phẩm"
        >
          {images.map((item, index) => (
            <button
              type="button"
              key={item.src}
              aria-label={`Ảnh ${index + 1} · ${item.label}`}
              aria-pressed={index === selected}
              onClick={() => select(index)}
            >
              <ProductImageFrame product={product} image={item} />
            </button>
          ))}
        </div>
      )}
      <dialog
        ref={modal}
        className="product-gallery-dialog"
        aria-label={`Ảnh phóng to · ${product.name}`}
        onClick={(event) => {
          if (event.target === event.currentTarget) modal.current?.close();
        }}
        onClose={() => {
          setZoomed(false);
          zoomTrigger.current?.focus();
        }}
      >
        <div className="product-gallery-dialog-content">
          <div className="product-gallery-tools">
            <button
              type="button"
              className="chip"
              aria-pressed={zoomed}
              onClick={() => setZoomed((value) => !value)}
            >
              {zoomed ? "Thu nhỏ −" : "Xem cận cảnh +"}
            </button>
            <button
              type="button"
              className="chip"
              onClick={() => modal.current?.close()}
            >
              Đóng ×
            </button>
          </div>
          <div className="product-gallery-stage">
            <div
              ref={viewport}
              className={`product-gallery-viewport${zoomed ? " is-zoomed" : ""}`}
              tabIndex={zoomed ? 0 : undefined}
              aria-label="Khung xem ảnh"
            >
              <ProductImageFrame
                key={image?.src}
                product={product}
                image={image}
              />
            </div>
            {arrows}
          </div>
          {caption}
        </div>
      </dialog>
    </section>
  );
}
