"use client";

import { useEffect, useState } from "react";
import { Bottle } from "./Bottle";
import { productGallery, type ImageProduct } from "./productImages";

type GalleryImage = ReturnType<typeof productGallery>[number];

export function ProductImageFrame({
  image,
  product,
  eager,
}: {
  image?: GalleryImage;
  product: ImageProduct;
  eager?: boolean;
}) {
  const [failed, setFailed] = useState<string>();
  return (
    <div className="product-image-frame">
      {!image || failed === image.src ? (
        <div
          className="product-image-fallback"
          role="img"
          aria-label={`Chưa có ảnh cho ${product.name}`}
        >
          <Bottle type={product.bottle} label={product.category} />
        </div>
      ) : (
        <img
          src={image.src}
          alt={`${image.label} · ${product.name}`}
          width={800}
          height={800}
          loading={eager ? "eager" : "lazy"}
          decoding="async"
          ref={element => {
            if (element?.complete && element.naturalWidth === 0) setFailed(image.src);
          }}
          onError={() => setFailed(image.src)}
        />
      )}
    </div>
  );
}

export function ProductImage({
  product,
  large = false,
  hoverPreview = false,
}: {
  product: ImageProduct;
  large?: boolean;
  hoverPreview?: boolean;
}) {
  const images = productGallery(product);
  const [index, setIndex] = useState(0);
  const [loaded, setLoaded] = useState<string>();
  const [hovered, setHovered] = useState(false);
  const shown = hoverPreview && hovered ? images[index] : undefined;

  useEffect(() => {
    if (
      !hovered ||
      index >= images.length - 1 ||
      window.matchMedia("(prefers-reduced-motion: reduce)").matches
    )
      return;
    const timeout = window.setTimeout(() => setIndex(index + 1), 1300);
    return () => window.clearTimeout(timeout);
  }, [hovered, images.length, index]);

  return (
    <figure
      className={`moc-product-image${large ? " moc-product-image-large" : ""}`}
      onPointerEnter={(event) => {
        if (
          hoverPreview &&
          event.pointerType === "mouse" &&
          images.length > 1
        ) {
          setIndex(1);
          setHovered(true);
        }
      }}
      onPointerLeave={() => setHovered(false)}
    >
      <div className="product-image-preview">
        <ProductImageFrame product={product} image={images[0]} eager={large} />
        {shown && shown.src !== images[0]?.src && (
          <img
            key={shown.src}
            className={loaded === shown.src ? "is-ready" : ""}
            src={shown.src}
            alt=""
            aria-hidden="true"
            width={800}
            height={800}
            decoding="async"
            onLoad={() => setLoaded(shown.src)}
            onError={() => setLoaded(undefined)}
          />
        )}
      </div>
      {(shown?.illustration || images[0]?.illustration) && (
        <figcaption>Ảnh minh họa</figcaption>
      )}
    </figure>
  );
}
