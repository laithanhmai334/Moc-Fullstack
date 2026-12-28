import { classifyWithRoboflow } from "@/lib/roboflow-skin";
import { MAX_SKIN_PHOTO_BYTES } from "@/lib/skin-photo";

export const runtime = "nodejs";

class PhotoTooLarge extends Error {}

async function readPhoto(request: Request) {
  const bytes = Number(request.headers.get("content-length"));
  if (bytes > MAX_SKIN_PHOTO_BYTES) throw new PhotoTooLarge();

  const reader = request.body?.getReader();
  if (!reader) return new Uint8Array();

  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    for (
      let next = await reader.read();
      !next.done;
      next = await reader.read()
    ) {
      size += next.value.byteLength;
      if (size > MAX_SKIN_PHOTO_BYTES) {
        await reader.cancel().catch(() => undefined);
        throw new PhotoTooLarge();
      }
      chunks.push(next.value);
    }
  } finally {
    reader.releaseLock();
  }

  const photo = new Uint8Array(size);
  let offset = 0;
  for (const chunk of chunks) {
    photo.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return photo;
}

// A hosted Next.js server cannot reach the private service, so the API relays the photo.
function qualityEndpoint(): { url: URL; headers: Record<string, string> } {
  const relayKey = process.env.SKIN_RELAY_KEY?.trim();
  if (relayKey) {
    const api = process.env.API_INTERNAL_URL || "http://localhost:8080";
    return {
      url: new URL("/api/internal/skin-photo/quality", api),
      headers: { "X-Moc-Relay-Key": relayKey },
    };
  }
  const service = process.env.SKIN_INFERENCE_URL || "http://127.0.0.1:8766";
  return { url: new URL("/quality", service), headers: {} };
}

function json(payload: unknown, status = 200) {
  return Response.json(payload, {
    status,
    headers: { "Cache-Control": "no-store" },
  });
}

function error(status: number, code: string) {
  return json({ error: code }, status);
}

export async function POST(
  request: Request,
  { params }: { params: Promise<{ operation: string }> },
) {
  const { operation } = await params;
  if (operation !== "quality" && operation !== "classify")
    return error(404, "not_found");
  const fetchSite = request.headers.get("sec-fetch-site");
  if (fetchSite && fetchSite !== "same-origin") return error(403, "forbidden");
  if (request.headers.get("content-type") !== "image/jpeg")
    return error(415, "invalid_photo");
  if (operation === "classify") {
    if (request.headers.get("x-moc-photo-consent") !== "roboflow") {
      return error(422, "photo_consent_required");
    }
  }

  let photo;
  try {
    photo = await readPhoto(request);
  } catch (cause) {
    return cause instanceof PhotoTooLarge
      ? error(413, "photo_too_large")
      : error(400, "invalid_photo");
  }
  if (!photo.byteLength) return error(400, "invalid_photo");

  try {
    const endpoint = qualityEndpoint();
    const response = await fetch(endpoint.url, {
      method: "POST",
      headers: { ...endpoint.headers, "Content-Type": "image/jpeg" },
      body: photo,
      cache: "no-store",
      redirect: "error",
      signal: AbortSignal.any([request.signal, AbortSignal.timeout(12_000)]),
    });
    const payload = await response.json();
    if (operation === "quality" || !response.ok || payload.status !== "ready") {
      return json(payload, response.status);
    }

    const apiKey = process.env.ROBOFLOW_API_KEY?.trim();
    if (!apiKey) return error(503, "photo_model_unconfigured");
    return json(await classifyWithRoboflow(photo, apiKey, request.signal));
  } catch {
    return error(503, "photo_service_unavailable");
  }
}
