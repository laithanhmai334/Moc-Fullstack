import { MAX_SKIN_PHOTO_BYTES } from "@/lib/skin-photo";
import type { SkinType, SkinPhotoPrediction, SkinPhotoQuality } from "@/types";

export async function requestPhoto<
  T extends SkinPhotoQuality | SkinPhotoPrediction,
>(
  operation: "quality" | "classify",
  photo: Blob,
  signal: AbortSignal,
  candidate?: SkinType,
) {
  let response: Response;
  try {
    response = await fetch(`/api/skin-assessment/${operation}`, {
      method: "POST",
      headers: {
        "Content-Type": "image/jpeg",
        ...(candidate && {
          "X-Moc-Questionnaire-Skin": candidate,
          "X-Moc-Photo-Consent": "roboflow",
        }),
      },
      credentials: "omit",
      body: photo,
      signal,
    });
  } catch {
    throw new Error(
      "Chưa kết nối được với dịch vụ phân tích ảnh. Hãy thử lại.",
    );
  }
  if (response.status === 413)
    throw new Error("Ảnh vượt quá giới hạn kích thước.");
  if (response.status === 422)
    throw new Error("Kết quả bảng hỏi chưa phù hợp để đối chiếu ảnh.");
  if (response.status === 400 || response.status === 415) {
    throw new Error("Không đọc được ảnh. Hãy chụp lại hoặc chọn ảnh khác.");
  }
  if (!response.ok)
    throw new Error("Dịch vụ phân tích ảnh đang gián đoạn. Hãy thử lại sau.");
  return (await response.json()) as T;
}

export async function makePhoto(
  source: CanvasImageSource,
  width: number,
  height: number,
) {
  const maxEdge = 1280;
  const scale = Math.min(1, maxEdge / Math.max(width, height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(width * scale));
  canvas.height = Math.max(1, Math.round(height * scale));
  const context = canvas.getContext("2d", { alpha: false });
  if (!context) throw new Error("Trình duyệt chưa thể xử lý ảnh.");
  context.fillStyle = "#ffffff";
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.drawImage(source, 0, 0, canvas.width, canvas.height);
  const jpeg = await new Promise<Blob | null>((resolve) =>
    canvas.toBlob(resolve, "image/jpeg", 0.9),
  );
  if (!jpeg || jpeg.type !== "image/jpeg")
    throw new Error("Trình duyệt chưa thể tạo ảnh JPEG.");
  if (jpeg.size > MAX_SKIN_PHOTO_BYTES)
    throw new Error("Ảnh vượt quá giới hạn kích thước.");
  return jpeg;
}
