"use client";

import {
  type ChangeEvent,
  type ReactNode,
  type Ref,
  useEffect,
  useRef,
  useState,
} from "react";
import type { SkinPhotoIssue, SkinPhotoQuality } from "@/types";
import { qualityMessages } from "./assessment";
import { makePhoto, requestPhoto } from "./photo-request";
import styles from "./skin-assessment.module.css";

export type PhotoDraft = {
  blob: Blob;
  status: "checking" | "ready" | "error" | SkinPhotoIssue;
  message?: string;
};

function PhotoPreview({ photo }: { photo: Blob }) {
  const image = useRef<HTMLImageElement>(null);
  useEffect(() => {
    const url = URL.createObjectURL(photo);
    if (image.current) image.current.src = url;
    return () => URL.revokeObjectURL(url);
  }, [photo]);

  // eslint-disable-next-line @next/next/no-img-element
  return <img ref={image} alt="Ảnh khuôn mặt đã chọn" />;
}

export function SkinPhoto({
  headingRef,
  photo,
  onPhoto,
  onWorking,
  disabled,
  children,
}: {
  headingRef: Ref<HTMLHeadingElement>;
  photo: PhotoDraft | null;
  onPhoto: (photo: PhotoDraft | null) => void;
  onWorking: (working: boolean) => void;
  disabled: boolean;
  children: ReactNode;
}) {
  const video = useRef<HTMLVideoElement>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const stream = useRef<MediaStream | null>(null);
  const request = useRef<AbortController | null>(null);
  const generation = useRef(0);
  const [mode, setMode] = useState<"idle" | "opening" | "camera" | "preparing">(
    "idle",
  );
  const [videoReady, setVideoReady] = useState(false);
  const [notice, setNotice] = useState("");

  useEffect(
    () => () => {
      generation.current += 1;
      request.current?.abort();
      stream.current?.getTracks().forEach((track) => track.stop());
    },
    [],
  );

  function closeCamera() {
    const current = stream.current;
    stream.current = null;
    current?.getTracks().forEach((track) => track.stop());
    if (video.current) video.current.srcObject = null;
    setVideoReady(false);
  }

  function cancelWork() {
    generation.current += 1;
    request.current?.abort();
    request.current = null;
    closeCamera();
    setMode("idle");
    onWorking(false);
  }

  async function openCamera() {
    setNotice("");
    if (!navigator.mediaDevices?.getUserMedia) {
      setNotice(
        "Camera cần HTTPS hoặc localhost. Bạn vẫn có thể chọn ảnh từ thiết bị.",
      );
      return;
    }
    onPhoto(null);
    onWorking(true);
    setMode("opening");
    const id = ++generation.current;
    try {
      const media = await navigator.mediaDevices.getUserMedia({
        audio: false,
        video: {
          facingMode: "user",
          width: { ideal: 1280 },
          height: { ideal: 960 },
        },
      });
      if (id !== generation.current || !video.current) {
        media.getTracks().forEach((track) => track.stop());
        return;
      }
      stream.current = media;
      for (const track of media.getVideoTracks()) {
        track.addEventListener(
          "ended",
          () => {
            if (stream.current !== media) return;
            cancelWork();
            setNotice("Camera đã ngắt. Hãy mở lại hoặc chọn ảnh từ thiết bị.");
          },
          { once: true },
        );
      }
      video.current.srcObject = media;
      setMode("camera");
      await video.current.play();
    } catch (error) {
      if (id !== generation.current) return;
      cancelWork();
      setNotice(
        error instanceof DOMException && error.name === "NotAllowedError"
          ? "Hãy cấp quyền camera trong trình duyệt hoặc chọn ảnh từ thiết bị."
          : "Chưa mở được camera. Hãy thử lại hoặc chọn ảnh từ thiết bị.",
      );
    }
  }

  async function checkPhoto(blob: Blob, id: number) {
    if (id !== generation.current) return;
    const controller = new AbortController();
    request.current = controller;
    onPhoto({ blob, status: "checking" });
    try {
      const quality = await requestPhoto<SkinPhotoQuality>(
        "quality",
        blob,
        controller.signal,
      );
      if (id === generation.current) onPhoto({ blob, status: quality.status });
    } catch (error) {
      if (id === generation.current)
        onPhoto({ blob, status: "error", message: (error as Error).message });
    } finally {
      if (id === generation.current) {
        request.current = null;
        setMode("idle");
        onWorking(false);
      }
    }
  }

  async function preparePhoto(create: () => Promise<Blob>) {
    setNotice("");
    onPhoto(null);
    onWorking(true);
    setMode("preparing");
    const id = ++generation.current;
    try {
      const pending = create();
      closeCamera();
      await checkPhoto(await pending, id);
    } catch (error) {
      if (id !== generation.current) return;
      cancelWork();
      setNotice(
        error instanceof Error ? error.message : "Chưa đọc được ảnh đã chọn.",
      );
    }
  }

  function capture() {
    const source = video.current;
    if (!source || !videoReady || !source.videoWidth || !source.videoHeight)
      return;
    void preparePhoto(() =>
      makePhoto(source, source.videoWidth, source.videoHeight),
    );
  }

  function chooseFile(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    event.target.value = "";
    if (!file) return;
    if (
      file.size > 10 * 1024 * 1024 ||
      !["image/jpeg", "image/png", "image/webp"].includes(file.type)
    ) {
      setNotice("Hãy chọn ảnh JPEG, PNG hoặc WebP tối đa 10 MB.");
      return;
    }
    void preparePhoto(async () => {
      const image = await createImageBitmap(file).catch(() => {
        throw new Error("Chưa đọc được ảnh. Hãy chọn một ảnh khác.");
      });
      try {
        if (image.width * image.height > 32_000_000)
          throw new Error("Hãy chọn ảnh dưới 32 megapixel.");
        return await makePhoto(image, image.width, image.height);
      } finally {
        image.close();
      }
    });
  }

  const quality = photo?.status;
  const cameraActive = mode === "opening" || mode === "camera";
  const qualityText =
    quality === "checking"
      ? "Đang kiểm tra chất lượng ảnh…"
      : quality === "ready"
        ? "Ảnh đạt yêu cầu để phân tích."
        : quality === "error"
          ? photo?.message
          : quality
            ? qualityMessages[quality]
            : mode === "opening"
              ? "Đang chờ quyền dùng camera…"
              : mode === "preparing"
                ? "Đang chuẩn bị ảnh…"
                : mode === "camera"
                  ? "Nhìn thẳng và đặt khuôn mặt vào giữa khung."
                  : null;

  return (
    <section className={styles.panel} aria-labelledby="skin-photo-heading">
      <h2 id="skin-photo-heading" ref={headingRef} tabIndex={-1}>
        Quét mặt (tùy chọn)
      </h2>
      <p>
        Dùng ánh sáng dịu và đều. Để lộ trán, hai má và cằm. Chọn ảnh mặt mộc,
        không dùng bộ lọc. Bạn cũng có thể xem kết quả ngay.
      </p>
      <div className={styles.viewfinder}>
        <video
          ref={video}
          hidden={mode !== "camera"}
          autoPlay
          playsInline
          muted
          onLoadedData={() => setVideoReady(true)}
          aria-label="Xem trước camera"
        />
        {photo && <PhotoPreview photo={photo.blob} />}
        {!photo && <div className={styles.faceGuide} aria-hidden="true" />}
        {!photo && mode !== "camera" && (
          <span className={styles.viewfinderLabel}>Chưa có ảnh</span>
        )}
      </div>
      <p className={styles.photoStatus} role="status">
        {qualityText}
      </p>
      {notice && (
        <p className="error" role="alert">
          {notice}
        </p>
      )}
      <div className={styles.actions}>
        {mode === "camera" && (
          <button
            type="button"
            className="primary"
            onClick={capture}
            disabled={!videoReady}
          >
            Chụp ảnh
          </button>
        )}
        {cameraActive && (
          <button type="button" className="chip" onClick={cancelWork}>
            Tắt camera
          </button>
        )}
        {mode === "idle" && (
          <>
            <button
              type="button"
              className="chip"
              onClick={openCamera}
              disabled={disabled}
            >
              Mở camera
            </button>
            <button
              type="button"
              className="chip"
              onClick={() => fileInput.current?.click()}
              disabled={disabled}
            >
              Chọn ảnh
            </button>
          </>
        )}
        {(photo || mode === "preparing") && (
          <button
            type="button"
            className="chip"
            onClick={() => {
              cancelWork();
              setNotice("");
              onPhoto(null);
            }}
            disabled={disabled}
          >
            {photo ? "Bỏ ảnh" : "Hủy chọn ảnh"}
          </button>
        )}
        <input
          ref={fileInput}
          type="file"
          accept="image/jpeg,image/png,image/webp"
          onChange={chooseFile}
          hidden
        />
      </div>
      <p className={styles.small}>
        Mộc kiểm tra chất lượng ảnh trước. Ảnh chỉ được gửi cho dịch vụ phân
        tích bên ngoài khi bạn đồng ý và bảng hỏi cho xu hướng rõ.
      </p>
      {children}
    </section>
  );
}
