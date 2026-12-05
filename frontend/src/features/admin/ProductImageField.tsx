"use client";
import { useEffect, useState } from "react";
import { api, message } from "@/lib/api";
export function ProductImageField({
  initialUrl = "",
  initialGallery,
  disabled = false,
  onUploading,
}: {
  initialUrl?: string;
  initialGallery?: string[];
  disabled?: boolean;
  onUploading: (busy: boolean) => void;
}) {
  const [url, setUrl] = useState(initialUrl);
  const [gallery, setGallery] = useState(initialGallery ?? []);
  const [galleryEdited, setGalleryEdited] = useState(false);
  const [preview, setPreview] = useState("");
  const [error, setError] = useState("");
  const [uploading, setUploading] = useState(false);
  useEffect(
    () => () => {
      if (preview) URL.revokeObjectURL(preview);
    },
    [preview],
  );
  async function upload(files: File[], additional = false) {
    setError("");
    if (!files.length || uploading) return;
    if (additional && files.length + gallery.length > 7) {
      setError("Có thể thêm tối đa 7 ảnh phụ.");
      return;
    }
    if (
      files.some(
        (file) =>
          !["image/jpeg", "image/png"].includes(file.type) ||
          file.size > 5 * 1024 * 1024,
      )
    ) {
      setError("Chọn ảnh JPEG/PNG tối đa 5 MiB.");
      return;
    }
    if (!additional) setPreview(URL.createObjectURL(files[0]));
    setUploading(true);
    onUploading(true);
    try {
      const csrf = await api<{ token: string }>("/auth/csrf");
      for (const file of files) {
        const body = new FormData();
        body.append("file", file);
        const response = await fetch("/api/admin/product-images", {
          method: "POST",
          credentials: "same-origin",
          headers: { "X-XSRF-TOKEN": csrf.token },
          body,
        });
        const result = await response
          .json()
          .catch(() => ({ message: "Không đọc được phản hồi tải ảnh" }));
        if (!response.ok)
          throw new Error(result.message || "Không tải được ảnh");
        if (additional) {
          setGallery((current) => [...current, result.imageUrl]);
          setGalleryEdited(true);
        } else {
          setUrl(result.imageUrl);
        }
      }
    } catch (err) {
      setError(message(err));
    } finally {
      setPreview("");
      setUploading(false);
      onUploading(false);
    }
  }
  return (
    <div className="product-image-field">
      <label>
        Ảnh chính (JPEG/PNG, tối đa 5 MiB)
        <input
          type="file"
          accept="image/jpeg,image/png"
          disabled={disabled || uploading}
          onChange={(e) => {
            const file = e.target.files?.[0];
            if (file) void upload([file]);
            e.target.value = "";
          }}
        />
      </label>
      <input type="hidden" name="imageUrl" value={url} />
      {(preview || url) && (
        <img
          className="admin-image-preview"
          src={preview || url}
          alt="Xem trước ảnh sản phẩm"
        />
      )}
      <p className="muted">
        {uploading
          ? "Đang tải ảnh…"
          : url
            ? "Đã có ảnh. Không chọn ảnh mới sẽ giữ nguyên ảnh này."
            : "Chọn ảnh trước khi tạo sản phẩm."}
      </p>
      {initialGallery && (
        <div className="admin-gallery-field">
          <label>
            Ảnh phụ ({gallery.length}/7)
            <input
              type="file"
              accept="image/jpeg,image/png"
              multiple
              disabled={disabled || uploading || gallery.length >= 7}
              onChange={(event) => {
                void upload(Array.from(event.currentTarget.files ?? []), true);
                event.currentTarget.value = "";
              }}
            />
          </label>
          {galleryEdited && (
            <input type="hidden" name="galleryEdited" value="true" />
          )}
          <div className="admin-gallery-previews">
            {gallery.map((image, index) => (
              <div key={image}>
                <input type="hidden" name="galleryImageUrls" value={image} />
                <img src={image} alt={`Ảnh phụ ${index + 1}`} loading="lazy" />
                <button
                  type="button"
                  className="chip"
                  disabled={disabled || uploading}
                  aria-label={`Bỏ ảnh phụ ${index + 1}`}
                  onClick={() => {
                    setGallery((current) =>
                      current.filter((src) => src !== image),
                    );
                    setGalleryEdited(true);
                  }}
                >
                  Bỏ
                </button>
              </div>
            ))}
          </div>
        </div>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}
